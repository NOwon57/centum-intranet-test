-- ════════════════════════════════════════════════════════════════════
-- 센텀 업무 앱: 푸시 알림용 서버 추가분 (초안 · 아직 어디에도 적용하지 않음)
-- 적용 순서: 시험 서버(centum-intranet-test)에서 확인 → 실서버.
-- 웹 인트라넷이 쓰는 기존 표(docs·profiles·app_owner)는 바꾸지 않는다. 트리거만 하나 더한다.
-- ════════════════════════════════════════════════════════════════════

-- 1) 기기 토큰: 한 직원이 휴대폰 여러 대를 쓸 수 있고, 한 기기를 다른 직원이 이어 쓸 수도 있다.
create table if not exists public.push_tokens (
  token      text primary key,
  user_id    uuid not null references auth.users(id) on delete cascade,
  platform   text not null default 'android',
  updated_at timestamptz not null default now()
);
alter table public.push_tokens enable row level security;
create policy push_tokens_select on public.push_tokens for select using (user_id = auth.uid());
-- 쓰기는 아래 함수로만(기기 주인이 바뀌면 예전 주인의 줄을 지워야 하는데, RLS로는 남의 줄을 못 지우므로)

create or replace function public.push_register(p_token text) returns void
language plpgsql security definer set search_path = public as $$
begin
  if not public.is_member() then raise exception 'denied' using errcode = '42501'; end if;
  if p_token is null or length(p_token) not between 20 and 4096 then raise exception 'bad_token'; end if;
  insert into public.push_tokens (token, user_id, updated_at) values (p_token, auth.uid(), now())
  on conflict (token) do update set user_id = excluded.user_id, updated_at = now();
end $$;

create or replace function public.push_unregister(p_token text) returns void
language sql security definer set search_path = public as $$
  delete from public.push_tokens where token = p_token and user_id = auth.uid();
$$;

-- 2) 알림 설정: 앱 설정 탭의 값(NotifyPrefs)을 JSON 그대로 둔다. 앱이 바꿀 때마다 올린다(PrefsStore.syncToServer).
--    {enabled, newConsult, tasks, docket, client,
--     remindMinutes:[30,10], remindScope:'MINE'|'ALL',          -- 상담 예약 알림은 기기가 울린다(서버는 쓰지 않음)
--     chatDefault:{DM,CASE,CHANNEL,ROOM: 'ALL'|'MENTION'|'OFF'},
--     chatOverride:{'<대화 key>': 'ALL'|'MENTION'|'OFF'}}       -- key: '@uid' '!사건 id' '#채널' '~방장:방'
--    Edge Function은 보내기 전에 이 값으로 거른다. 앱도 받을 때 한 번 더 거른다(설정이 막 바뀐 경우 대비).
create table if not exists public.notify_prefs (
  user_id    uuid primary key references auth.users(id) on delete cascade default auth.uid(),
  prefs      jsonb not null default '{}'::jsonb,
  updated_at timestamptz not null default now()
);
alter table public.notify_prefs enable row level security;
create policy notify_prefs_own on public.notify_prefs for all using (user_id = auth.uid()) with check (user_id = auth.uid());

-- 메시지 알림을 보낼지(Edge Function이 service role로 부른다). mentioned: 이 글이 받는 사람을 불렀는지
--  · 사건방: 요약 문서 men.<uid>가 이 글 시각이면 언급(웹 crSend가 적는 값)
--  · 채널: 평문 text에 '@<받는 사람 이름>'이 있으면 언급(웹은 채널 언급을 따로 저장하지 않음)
--  · 개인 대화·톡방: 언급을 알 수 없으므로 '언급만'은 '모든 메시지'로 본다(앱 NotifyPrefs와 같은 규칙)
create or replace function public.notify_chat_allowed(p_user uuid, p_conv text, p_mentioned boolean) returns boolean
language sql stable security definer set search_path = public as $$
  with p as (select coalesce((select prefs from public.notify_prefs where user_id = p_user), '{}'::jsonb) as j),
  t as (select case left(p_conv, 1) when '@' then 'DM' when '!' then 'CASE' when '#' then 'CHANNEL' when '~' then 'ROOM' end as ty),
  m as (
    select coalesce(
      p.j->'chatOverride'->>p_conv,
      p.j->'chatDefault'->>t.ty,
      case t.ty when 'CASE' then 'MENTION' when 'CHANNEL' then 'MENTION' else 'ALL' end
    ) as mode, t.ty, p.j from p, t
  )
  select coalesce((m.j->>'enabled')::boolean, true) and case
    when m.mode = 'OFF' then false
    when m.mode = 'MENTION' and m.ty in ('CASE', 'CHANNEL') then p_mentioned
    else true
  end from m;
$$;
revoke all on function public.notify_chat_allowed(uuid, text, boolean) from public, anon, authenticated;

-- 3) 알림함: 보낸 알림 기록(앱 알림 탭). Edge Function이 service role로 쓴다.
create table if not exists public.notify_log (
  id         bigint generated always as identity primary key,
  user_id    uuid not null references auth.users(id) on delete cascade,
  kind       text not null,                          -- messages|consults|tasks|docket|client (앱 AlertKind와 같음)
  title      text not null,
  route      text,                                   -- 앱에서 열 화면: consult/<id>, chat/@<uid>, task/<id> …
  src_path   text,                                   -- 원인이 된 docs.path
  created_at timestamptz not null default now(),
  read_at    timestamptz
);
create index if not exists notify_log_user on public.notify_log (user_id, created_at desc);
alter table public.notify_log enable row level security;
create policy notify_log_select on public.notify_log for select using (user_id = auth.uid());
create policy notify_log_read   on public.notify_log for update using (user_id = auth.uid()) with check (user_id = auth.uid());

-- 4) docs 트리거 → Edge Function 'push'
--  · 보낸 사람(actor)은 auth.uid()로 정한다. docs.updated_by는 새 문서를 넣을 때 클라이언트가 아무 값이나 넣을 수 있고,
--    대화 요약 문서(dmt/roomt)는 직원 누구나 쓸 수 있어서 믿으면 안 된다.
--  · 알림과 관계없는 경로는 여기서 걸러 Edge Function 호출을 줄인다.
--  · pg_net은 비동기라 웹 인트라넷의 저장이 느려지지 않는다. 실패해도 저장은 그대로 된다.
--  · 함수 주소와 비밀값은 Vault에 둔다: select vault.create_secret('<url>', 'push_fn_url'); select vault.create_secret('<랜덤>', 'push_fn_secret');
create or replace function public.docs_push_hook() returns trigger
language plpgsql security definer set search_path = public as $$
declare
  p text := new.path;
  hit boolean;
  url text; sec text;
begin
  hit := (tg_op = 'INSERT' and (
            p ~ '^consultations/[^/]+$'
         or p ~ '^dmt/[^/]+/m/[^/]+$'
         or p ~ '^roomt/[^/]+/m/[^/]+$'
         or p ~ '^caseroom/[^/]+/m/[^/]+$'
         or p ~ '^messages/[^/]+$'
         or p ~ '^track/[0-9a-f]{40}/(chat|files)/[^/]+$'
         or p ~ '^tasks/[^/]+$'))
      or (tg_op = 'UPDATE' and p ~ '^tasks/[^/]+$' and (
            new.data->>'cur'      is distinct from old.data->>'cur'
         or new.data->>'status'   is distinct from old.data->>'status'
         or new.data->>'approver' is distinct from old.data->>'approver'));
  if not hit then return null; end if;

  select decrypted_secret into url from vault.decrypted_secrets where name = 'push_fn_url';
  select decrypted_secret into sec from vault.decrypted_secrets where name = 'push_fn_secret';
  if url is null then return null; end if;

  perform net.http_post(
    url := url,
    headers := jsonb_build_object('Content-Type', 'application/json', 'x-push-secret', coalesce(sec, '')),
    body := jsonb_build_object(
      'op', tg_op, 'path', p, 'actor', auth.uid(),
      -- 큰 문서는 보내지 않는다(Edge Function이 필요한 칸만 다시 읽음). 암호문(dmt/roomt의 m)은 내용이 아니라 모양만 쓴다.
      'new', case when octet_length(new.data::text) <= 20000 then new.data end,
      'old', case when tg_op = 'UPDATE' then jsonb_build_object('cur', old.data->'cur', 'status', old.data->'status', 'approver', old.data->'approver') end
    ),
    timeout_milliseconds := 3000
  );
  return null;
end $$;

drop trigger if exists docs_push on public.docs;
create trigger docs_push after insert or update on public.docs
  for each row execute function public.docs_push_hook();

-- 5) 예약 알림(기한·기일): pg_cron을 켠 뒤
--   create extension if not exists pg_cron;
--   매일 08:30(한국 시각 = UTC 23:30 전날)  : 오늘·내일 기한, 오늘 기일
--   매일 18:00(한국 시각 = UTC 09:00)       : 내일 기일 미리 알림
--   select cron.schedule('push-daily-am', '30 23 * * *', $$ select net.http_post(url := (select decrypted_secret from vault.decrypted_secrets where name='push_daily_url'), headers := jsonb_build_object('x-push-secret',(select decrypted_secret from vault.decrypted_secrets where name='push_fn_secret')), body := '{"slot":"am"}'::jsonb) $$);
--   select cron.schedule('push-daily-pm', '0 9 * * *',  $$ ... body := '{"slot":"pm"}' ... $$);
