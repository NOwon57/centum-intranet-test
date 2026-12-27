/* 센텀 인트라넷 시험 서버: 화면의 파일 주소(<base>_blob/<id>)를 Supabase 비공개 파일 보관함에서 로그인 정보로 받아 온다.
   파일은 올릴 때마다 새 id라 내용이 바뀌지 않으므로 이 기기에 저장해 두고 다시 쓴다(로그아웃하면 지움). */
const SB_URL = 'https://tgnzmwvfvackjldwngxn.supabase.co';
const SB_KEY = 'eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJpc3MiOiJzdXBhYmFzZSIsInJlZiI6InRnbnptd3ZmdmFja2psZHduZ3huIiwicm9sZSI6ImFub24iLCJpYXQiOjE3OTI2NzY1NDEsImV4cCI6MjEwODI1MjU0MX0.YgpXVAHXFibMACKUxGV6UegoZMvTFwSFma_xkdjYHQU';
const TRK_FN = 'swift-endpoint'; /* 의뢰인 파일 함수(대시보드에서 만든 이름) */
const BASE = new URL(self.registration.scope).pathname;
const PFX = BASE + '_blob/';
const CACHE = 'sbx-blobs-v3'; /* v229: 예전에 저장해 둔 신분증 사진이 남지 않게 새로 시작한다 */
let TOKEN = null;
let CKEY = null; /* 의뢰인 진행 조회: 로그인 대신 조회 키로 그 사람 서류만 받음 */
let CPASS = null; /* 본인 확인을 마친 기기의 통과표(v233): 이것이 없으면 서버가 파일을 주지 않는다 */
const keep = (d) => { if (/^[0-9a-f]{40}$/.test(d.key || '')) { CKEY = d.key; CPASS = /^[0-9a-f]{64}$/.test(d.pass || '') ? d.pass : null; } };

self.addEventListener('install', () => self.skipWaiting());
self.addEventListener('activate', (e) => e.waitUntil(caches.keys().then((ks) => Promise.all(ks.filter((k) => /^sbx-blobs-/.test(k) && k !== CACHE).map((k) => caches.delete(k)))).then(() => self.clients.claim())));
self.addEventListener('message', (e) => {
  const m = e.data || {};
  if (m.type === 'token') TOKEN = m.token || null;
  else if (m.type === 'client') keep(m);
  else if (m.type === 'claim') self.clients.claim();
  else if (m.type === 'logout') { TOKEN = null; caches.delete(CACHE); }
  else if (m.type === 'forget' && /^[0-9a-f]{32}$/.test(m.id || '')) caches.open(CACHE).then((c) => c.delete(PFX + m.id));
});

/* 열려 있는 화면 모두에 로그인 정보를 물어 먼저 온 것을 쓴다. 컴퓨터가 깨어난 직후면 화면이 새로 받아서 주므로 6초까지 기다린다(v231).
   로그인 정보가 없다고 답한 화면이 있으면(의뢰인 조회 화면 등) 나머지는 1.5초만 더 기다린다 — 파일만 띄운 탭은 답하지 않는다 */
async function askToken() {
  const cs = await self.clients.matchAll({ type: 'window', includeUncontrolled: true });
  return new Promise((res) => {
    let left = cs.length, to = setTimeout(() => res(null), left ? 6000 : 0);
    cs.forEach((c) => {
      const mc = new MessageChannel();
      mc.port1.onmessage = (ev) => {
        const d = ev.data || {}; keep(d);
        clearTimeout(to); if (d.token || !--left) res(d.token || null); else to = setTimeout(() => res(null), 1500);
      };
      c.postMessage({ type: 'token?' }, [mc.port2]);
    });
  });
}

/* 의뢰인: trk-file 함수가 그 조회 키의 서류인지 확인하고 5분짜리 주소를 준다 */
async function pullClient(id) {
  const a = await fetch(SB_URL + '/functions/v1/' + TRK_FN, { method: 'POST', headers: { 'Content-Type': 'application/json', apikey: SB_KEY, Authorization: 'Bearer ' + SB_KEY }, body: JSON.stringify({ action: 'url', key: CKEY, id, pass: CPASS || undefined }) });
  if (!a.ok) return new Response('', { status: 404 });
  const b = await a.json().catch(() => null);
  if (!b || !b.url) return new Response('', { status: 404 });
  return fetch(b.url);
}

/* 신분증 사진(v229): 열 때마다 서버에서 60초짜리 표를 받아야 열린다(볼 수 있는 사람만, 받을 때마다 서버에 기록). ok 열어도 됨 · no 볼 수 없음 · 그 밖 신분증 사진이 아님.
   표가 아직 살아 있는 60초 안에 다시 열어도 신분증인 줄 알고 저장해 두지 않도록, 처음 받는 파일은 늘 함께 물어본다 */
async function ticket(id, t) {
  try {
    const r = await fetch(SB_URL + '/rest/v1/rpc/blob_ticket', { method: 'POST', headers: { 'Content-Type': 'application/json', Authorization: 'Bearer ' + t, apikey: SB_KEY }, body: JSON.stringify({ p_id: id }) });
    return r.ok ? await r.json() : '';
  } catch (e) { return ''; }
}

async function getBlob(id) {
  const cache = await caches.open(CACHE);
  const hit = await cache.match(PFX + id);
  if (hit) return hit;
  const pull = (t) => fetch(SB_URL + '/storage/v1/object/authenticated/blobs/' + id, { headers: { Authorization: 'Bearer ' + t, apikey: SB_KEY }, cache: 'no-store' });
  let tk = '';
  const take = async (t) => { const [x, k] = await Promise.all([pull(t), ticket(id, t)]); tk = k; return k === 'ok' && !x.ok ? pull(t) : x; };
  let t = TOKEN || (TOKEN = await askToken());
  let r = t ? await take(t) : null;
  if (r && !r.ok && r.status !== 404 && tk !== 'no') { TOKEN = await askToken(); r = TOKEN ? await take(TOKEN) : null; } /* 로그인 정보가 바뀐 경우 한 번 더 */
  if (tk === 'no') return new Response('신분증 사진은 담당자와 대표만 볼 수 있습니다.', { status: 403, headers: { 'Content-Type': 'text/plain; charset=utf-8', 'Cache-Control': 'no-store' } });
  if (!r && CKEY) r = await pullClient(id);
  if (!r) return new Response('로그인이 필요합니다.', { status: 401, headers: { 'Content-Type': 'text/plain; charset=utf-8' } });
  if (!r.ok) return new Response('파일을 찾을 수 없습니다.', { status: 404, headers: { 'Content-Type': 'text/plain; charset=utf-8' } });
  const type = r.headers.get('Content-Type') || 'application/octet-stream';
  const body = await r.blob();
  if (tk === 'ok') return new Response(body, { status: 200, headers: { 'Content-Type': type, 'Cache-Control': 'no-store' } }); /* 신분증 사진은 이 기기에 저장해 두지 않는다 */
  const res = new Response(body, { status: 200, headers: { 'Content-Type': type, 'Cache-Control': 'private, max-age=31536000, immutable' } });
  try { await cache.put(PFX + id, res.clone()); } catch (e) {}
  return res;
}

/* ── 파일을 안전하게 열기(v228) ──
   이 주소(/_blob/…)는 인트라넷과 같은 주소라, 파일 속에 든 코드가 여기서 실행되면 직원 로그인 정보를 읽을 수 있다.
   그래서 화면에 바로 여는 것은 사진·PDF·글·소리·영상뿐이고, 그 밖(HTML·SVG·XML·한글·엑셀·압축 등)은 늘 내려받기로 준다.
   종류를 속여도(예: 사진이라 적힌 HTML) nosniff 때문에 적힌 종류로만 다룬다. */
const OPEN = /^(image\/(jpeg|pjpeg|png|gif|webp|bmp|avif|heic|heif)|application\/pdf|text\/plain|(audio|video)\/[a-z0-9.+-]+)$/;
const INFRAME = /^(document|iframe|frame|embed|object)$/;
/* 내려받는 파일 이름: 링크가 있는 화면에 물어본다(모르면 파일 번호) */
async function askName(id) {
  const cs = await self.clients.matchAll({ type: 'window', includeUncontrolled: true });
  const got = await Promise.all(cs.map((c) => new Promise((res) => {
    const mc = new MessageChannel(), to = setTimeout(() => res(''), 500);
    mc.port1.onmessage = (ev) => { clearTimeout(to); res(String((ev.data && ev.data.name) || '')); };
    c.postMessage({ type: 'name?', id }, [mc.port2]);
  })));
  return (got.find((x) => x) || id).replace(/[\u0000-\u001f\u007f\\/:*?"<>|\u202a-\u202e\u2066-\u2069]/g, '_').slice(0, 150);
}
async function guard(r, req, id) {
  if (!r.ok) return r;
  const raw = r.headers.get('Content-Type') || 'application/octet-stream', type = raw.split(';')[0].trim().toLowerCase();
  const nav = req.mode === 'navigate' || INFRAME.test(req.destination), open = OPEN.test(type);
  const h = { 'Content-Type': raw, 'X-Content-Type-Options': 'nosniff', 'Cache-Control': r.headers.get('Cache-Control') === 'no-store' ? 'no-store' : 'private, max-age=31536000, immutable', 'Referrer-Policy': 'no-referrer' };
  if (!open) h['Content-Security-Policy'] = "default-src 'none'; sandbox";
  else if (/^(image|text)\//.test(type)) h['Content-Security-Policy'] = "default-src 'none'; style-src 'unsafe-inline'; img-src 'self' data:";
  if (nav && !open) { h['Content-Type'] = 'application/octet-stream'; h['Content-Disposition'] = "attachment; filename*=UTF-8''" + encodeURIComponent(await askName(id)); }
  return new Response(r.body, { status: 200, headers: h });
}

self.addEventListener('fetch', (e) => {
  const u = new URL(e.request.url);
  if (u.origin !== self.location.origin || !u.pathname.startsWith(PFX) || e.request.method !== 'GET') return;
  const id = u.pathname.slice(PFX.length);
  if (!/^[0-9a-f]{32}$/.test(id)) return;
  e.respondWith(getBlob(id).then((r) => guard(r, e.request, id)).catch(() => new Response('파일을 받지 못했습니다.', { status: 502, headers: { 'Content-Type': 'text/plain; charset=utf-8' } })));
});
