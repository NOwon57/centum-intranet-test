# 웹 ↔ 앱 공통 자료 규격 v0.1

**출처**
- 배포본 `index.html`(인트라넷 v217·v218)
- 시험 서버의 표 구조·접근 규칙. Supabase에서 직접 확인했고, 자료 내용은 읽지 않았다.

웹 원본(비공개 저장소 `centum-intranet`)이 기준이다. 웹 규칙이 바뀌면 이 문서를 먼저 고친다. "(추정)"은 코드에서 직접 보지 못하고 짐작한 것이다.

## 0. 공통

### 0.1 서버 표

| 표 | 칸 | 쓰임 |
|---|---|---|
| `docs` | `path`(기본 키), `parent`(생성 칸: 마지막 id를 뺀 경로), `id`(생성 칸), `data jsonb`(≤1MB), `rev`(일련번호, 바뀔 때마다 늘어남), `updated_at`, `updated_by` | 모든 업무 자료 |
| `profiles` | `id`, `login`, `name` | 계정 이름(누구나 읽기) |
| `app_owner` | `user_id` | 대표 개발자 한 명 |
| `leases` | `path`, `holder`, `exp` | 짧은 잠금(`doc_acquire`) |
| `trk_assets` | `asset`, `key` | 의뢰인 파일과 조회 키 연결 |

- `path`는 `컬렉션/문서[/컬렉션/문서…]`처럼 짝수 마디로 된다.
- `docs` 표의 변경은 Realtime(`supabase_realtime`)으로 나간다.
- `docs_touch` 트리거는 **고칠 때만** `rev`·`updated_at`·`updated_by`(= `auth.uid()`)를 다시 적는다. 새 문서는 `updated_by`를 클라이언트가 넣을 수 있다.

### 0.2 서버 함수

| 함수 | 쓰임 |
|---|---|
| `doc_merge(p_path, p_patch)` | 깊은 병합(웹 `update`). 문서가 없으면 오류 `missing`. `null`을 넣었을 때 키를 지우는지 `null`로 두는지는 확인 필요 |
| `doc_acquire(p_path, p_holder, p_ttl_ms)` | 짧은 잠금. 암호 키를 만들 때 쓴다 |
| `trk_read`, `trk_write` | 의뢰인 조회(로그인 없음) 전용 |
| `can_read(path)` / `can_write(path)` | 접근 규칙 |

### 0.3 접근 규칙(RLS)

| 경로 | 읽기 | 쓰기 |
|---|---|---|
| `data/users/<uid>/…` | 본인만 | 본인만 |
| `staffreq/<uid>/…` | 대표 또는 본인 | 대표 또는 본인 |
| `staff/…`, `photos/…` | 직원 전체 | 대표만 |
| `pub/<uid>/…` | 직원 전체 | 대표, 또는 직원인 본인 |
| 그 밖 전부 | 직원 전체 | 직원 전체 |

"직원" = `app_owner`에 있거나 `staff/<uid>` 문서가 있음(`is_member()`). 파일 보관함 `blobs`도 직원 전체가 읽고 쓴다. **역할별 제한은 웹 화면에서만 한다.**

### 0.4 값 규칙

- **id:** 새 문서 id는 `genId`(영문 소문자+숫자 20자), 파일 id는 `hex32`(16진수 32자)다. 업무 과제·회의 id만 `Date.now().toString(36)+무작위`다.
- **시각·날짜·금액:**
  - `…At` 칸은 모두 epoch 밀리초 숫자다.
  - 날짜는 `'YYYY-MM-DD'` 문자열, 시각은 `'HH:MM'` 문자열이다.
  - 금액은 원 단위 정수다.
- **시계 차이:** 기기마다 시계가 조금씩 다르다. 5분(`SKEW`)까지 앞선 시각은 받아들이고, 그보다 앞선 값은 믿지 않는다.
- **로그인:** 아이디 `^[a-z0-9][a-z0-9._-]{2,29}$`를 이메일 `<아이디>@login.<ref>.supabase.co`로 바꿔 쓴다. 비밀번호는 8자 이상이다.

## 1. 상담 `consultations/<id>`

| 칸 | 뜻 |
|---|---|
| `name`, `phone`(`010-1234-5678`), `email`, `message`, `time`(자유 문구) | 상담 신청 내용 |
| `date` `'YYYY-MM-DD'` / `dayPref` `any\|weekday\|weekend` | 연락받고 싶은 날 |
| `at` | 받은 시각 |
| `status` | `'new'` 또는 `'done'`만 쓴다 |
| `source:'staff'`, `channel`, `by` | 직원이 직접 넣은 상담 |
| `ref`(`naver\|youtube\|insta\|threads\|friend\|poster\|card\|etc`), `src`(QR) | 알게 된 경로 |
| **`owner`**(uid), `ownerAt`, `ownerBy` | **상담 담당.** 담당 없는 상담을 처음 연 직원이 담당이 된다(`csOnOpen`) |
| `wsSt` `'doing'\|null`, `wsAt` | 업무판 상태 |
| `appt {date,time,mode:'visit'\|'phone',note,eventId,sentAt,by,n}` | 상담 예약. `events`에 kind `consult` 문서도 만든다 |
| `miss {n,at,by,next:{date,time}}` | 부재중 횟수, 다시 걸 시각 |
| `memo`(+`At`/`By`), `draft {…}` | 메모, 사건 등록 전 초안 |
| `sheet {…}` | 상담 기록지(아래) |
| `calls {id:{asset,name,size,mime,enc,dur,at,by,src,tx,del}}`, `callNote`, `callSum` | 통화 녹음 |
| `lost {r,at,by}` | 수임하지 못한 까닭 |
| `caseId`, `doneAt`, `doneBy`, `firstAt` | 연락 완료, 또는 사건으로 등록함 |
| **`delAt`/`delBy`**, `restAt` | 지움(보관), 되살림. 보관 72시간 뒤 `csstats/<id>`에 익명 통계를 남기고 완전히 지운다 |

**묶음(`csGroup`).** 위에서부터 처음 맞는 묶음이 된다.
1. **보관:** `delAt`이 있거나, 완료·등록한 뒤 다음 날 0시가 지났다.
2. **완료:** `caseId`가 있거나 `status=='done'`이다.
3. **예약:** 담당이 직원 명단에 있고 `appt`가 있다.
4. **새 상담:** 그 밖. 받은 지 24시간이 지난 새 상담은 "늦음"으로 표시한다.

**상담 기록지 `sheet`**
- 금액(원):
  - 채무: `unsecured`, `secured`, `priorityDebt`
  - 재산: `realestate`, `deposit`, `cash`, `insurance`, `car`, `retirement`, `otherAsset`, `avoidanceValue`
  - 소득·공제: `monthlyIncome`, `living`, `extraLiving`, `otherDeduct`, `manualPay`, `lumpSum`
- 정수: `dependents`, `creditors`, `months`(1~60, 기본 36)
- 고르는 칸:
  - `incomeType`: 급여소득 / 영업소득 / 기타
  - `prior`: 없음 / 개인회생 / 개인파산·면책 / 확인 필요
  - `proc`: 상담 / 수임 / 서류수집 / 신청준비 / 접수 / 보정 / 개시 / 인가
  - `rateBase`: `unsecured` / `all`
- 글: `job`, `court`, `caseNo`, `manager`, `cause`, `avoidance`, `reviewMemo`
- 날짜: `birth`, `consultDate`
- 확인란(`true`/`false`): `cIncome`, `cDebt`, `cCreditor`, `cAsset`, `cAvoid`, `cTax`, `cLease`, `cInsurance`, `cFeasible`
- 계산: **가용소득 = monthlyIncome − living − extraLiving − otherDeduct**

## 2. 업무 과제 `tasks/<id>`

| 칸 | 뜻 |
|---|---|
| `title`, `desc`, `pri` `high\|mid\|low`(긴급/보통/낮음), `due` `'YYYY-MM-DD'\|''` | |
| `by` | 만든 사람 |
| `kind` `solo\|step\|group` | 없으면 `step` |
| **`cur`** | 지금 맡은 사람 |
| **`approver`** | 완료를 승인할 사람 |
| `steps [{uid,label}]`, `si`, `prev` | 넘기는 순서, 지금 몇 번째인지, 받은 곳 |
| `mem {uid:{at,by,del}}` | 함께 하는 사람 |
| **`status`** | `new` 받은 업무 · `doing` 진행 중 · `review` 확인 요청 · `done` 완료 |
| `reqBy`, `reqAt`, `rej {at,by,note}`, `doneAt` | |
| `at`, `curAt`, `updatedAt` | `curAt`: 지금 맡은 사람이 받은 시각 |
| `archived`, `archivedAt` | 보관 |
| `open`, `ym` `'YYYY-MM'` | `open = !archived && status!='done'`. 목록을 이 값으로 고른다 |
| `cases {사건:{at,by,del}}`, `caseId`(예전 칸) | 연결된 사건 |
| `check{}`, `files{}`, `cm{}`(댓글), `memo{}`, `log{}` | 모두 id를 키로 한 묶음이다(깊은 병합으로 서로 안 덮어씀). 지울 때는 `del` 표시 |
| `chan`, `meet` | 연결된 채널, 회의 |

- **판단 기준:**
  - **내 차례:** 보관이 아니고, 내 것이며, `status`가 `new` 또는 `doing`이다.
  - **내 것:** 함께 하는 업무(`group`)면 `mem`에 있고 `del`이 없는 사람이다. 그 밖에는 `cur`가 나다.
  - **승인할 업무:** `status=='review' && approver==나`.
- **흐름:**
  - 시작 → `doing`
  - 넘기기 → `cur`=받는 사람, `status`=`new`, `prev` 기록
  - 완료 요청: 승인이 필요 없으면(혼자/함께 하는 업무이거나, 만든 사람 = 맡은 사람 = 승인자) 바로 `done`, 아니면 `review`
  - 승인 → `done` / 반려 → `doing` + `rej`

## 3. 사건 `cases/<id>`

- **기본:** `title`, `client`, `phone`, `email`, `type`, `due`, `memo`, `source`, `consultId`, `sheet`, `createdAt/By`, `updatedAt/By`
- **담당:** `owners [uid]`, `ownerEtc`(직원 아닌 이름), `owner`(표시용 문자열). `rel {uid:{at,t,del}}`은 업무로 이어진 직원이다.
- **진행 단계:** `st4` = 1 수임 · 2 법원 접수 · 3 보정 · 4 면책
  - 함께 적는 칸: `st16`, `stage`, `sv:2`
  - `s4 {k:{startAt,doneAt,doneBy,due,backWhy,backAt}}`: 단계마다 **기한** `due`(설정 `orgcfg/stage4.v2`의 일수로 계산)
  - 기록: `l4`(단계 기록), `history [...]`
- **법원 관련:**
  - `ct4 {meetD,meetT,months,due,disc}`: 채권자집회 날짜·시각, 면책 결정일(= 종결)
  - `ci {kind,court,no,recv,officer,…}`: 사건 정보(날짜는 문자열)
  - `cev {}`: 법원 기록
  - 보정 회차: `steps16[10].rnd{id:{n,fix(기한),date(제출일),…}}`
- **서류 요청:** `bx{id:{name,st:none|req|closed,req{docs,desc,due},files,log}}`
- **의뢰인 조회:**
  - 조회 키: `access {code, key}`, 키 = `SHA-256('centum-track|'+이름(공백 뺌)+'|'+CODE)`의 16진수 앞 40자
  - 의뢰인에게 보이는 요약: `track/<key>/info/main`
- **종결:** `ct4.disc`가 있으면 종결이고, 다음 날 보관으로 간다. 지울 때는 완전히 지운다.
- **의뢰인 활동:** 의뢰인이 무언가 하면 `clientAt`가 늘어난다. 직원이 열면 `seenAt`을 적는다. `clientAt > seenAt`이면 새 소식이 있다.

## 4. 직원 `staff/<uid>`, 가입 신청 `staffreq/<uid>`

- **`staff/<uid>`:** `{name, dept, title, role, approvedAt, approvedBy}`
  - `role`: `owner`(대표 개발자) / `chief`(대표 법무사) / `lawyer`(법무사) / `staff`(직원)
  - 대표 법무사는 한 명뿐이다.
- **가입 신청 `staffreq/<uid>`:** `{name, dept, title, note, status:'pending', at}`
  - 대표 개발자가 승인하면 `staff/<uid>`를 만들고 신청을 지운다.
  - 거절하면 `status:'rejected'`로 둔다.
- **BOSS:** `role=='owner'`인 직원의 uid. 사무소 장부는 `staffreq/<BOSS>/…`에 있다(`ledger`, `income`, `pay`, `hrdocs`, `docket`).
- `staffreq/<BOSS>/docket`은 **전자사건부**(협회 제출용 수임 장부)다. 기일이 아니다.

## 5. 일정 `events/<id>`, 회의 `meetings/<id>`

- **`events`:** `{date, time, title, kind, memo, uid, at, editedAt, editedBy, caseId?, consultId?, meetingId?}`
  - `kind`: `court`(기일) / `consult` / `meeting` / `due` / `office` / `etc`
  - 사무소 전체가 함께 본다. `uid`는 만든 사람일 뿐이다.
- **기일이 있는 곳:** `events`(kind `court`), 사건의 `ct4.meetD`(채권자집회), `ci`의 날짜들.
- **`meetings`:** `{title, date, time, end, mode, place, link, host, mem[], agenda{}, todos{id:{t,who,due,taskId}}, st:plan|done|cancel, eventId, …}`

## 6. 메신저

| 종류 | 화면 키 | 요약(목록) | 메시지 | 암호화 |
|---|---|---|---|---|
| 채널 | `#<id>` | `channels/<id>` {name, icon, archived, …}, 읽음 `chanread/<id>`.read{uid: ms} | `messages/<id>` {ch, text, uid, at, file, task, sys?, sch?} | 없음 |
| 사건방 | `!<사건 id>` | `caseroom/<사건>` {last, lastAt, lastFrom, men{uid: ms}} | `caseroom/<사건>/m/<id>` {uid, text, at, file, re?} | 없음 |
| 개인 대화 | `@<상대 uid>` | `dmt/<uidA:uidB>`(두 uid 정렬) {lastAt, lastFrom, read{uid: ms}} | `dmt/<pair>/m/<id>` 암호문 | 있음 |
| 톡방 | `~<방장:id>` | 방 문서 `pub/<방장>/rooms/<id>` {name, members[], kv, keys, since, gone, createdAt}, 요약 `roomt/<방장:id>` {lastAt, lastFrom, read} | `roomt/<방장:id>/m/<id>` 암호문 | 있음 |

- **요약 문서(`dmt`, `roomt`)는 직원 누구나 쓸 수 있으므로 믿지 않는다.** 내용은 서명과 키가 맞는 메시지만 보여 준다.
- **읽음 표시:** 각자 본 마지막 메시지 시각을 `read.<자기 uid>`에 적는다. 값이 늘어날 때만 적고, 요약 문서가 없으면 새로 만들지 않는다.
- **입력 중 표시:** `typing/<키>`
- **확인 필요:** 채널 글의 멘션 저장 형식, 사건방 참여자 규칙(`crPart`)

### 6.1 암호화 형식(개인 대화·톡방)

- **키 문서:** `data/users/<본인>/dmkey` = `{priv, pub, spriv, spub, at}`(JWK)
  - `priv`·`pub`: ECDH P-256
  - `spriv`·`spub`: ECDSA P-256
- **공개 키:** `pub/<uid>` = `{k: ECDH 공개 JWK, s: ECDSA 공개 JWK, at, ph?(프로필 사진)}`
- **키 만들기:** 키가 없을 때만 `doc_acquire('data/users/<본인>/dmkey', 탭 id, 8000)`로 잠근 뒤 만든다. 이미 있으면 절대 새로 만들지 않는다.
- **1:1 키:** ECDH(내 개인 키, 상대 `pub/<uid>.k`)의 공유값 32바이트를 그대로 AES-256-GCM 키로 쓴다.
- **메시지 문서:** `{from, at, kv?, iv, ct, sg}`
  - `iv`는 12바이트다. 모든 값은 표준 base64다.
  - `from`: `^[A-Za-z0-9_-]{1,64}$`
  - `kv`: 톡방은 필수(1 이상 정수), 개인 대화에는 없어야 한다.
  - `cid`: 개인 대화는 정렬한 두 uid를 `:`로 이은 값, 톡방은 `<방장 uid>:<방 id>`다.
  - **AAD** = `v3|<kind>|<cid>|<from>|<at>|<kv 또는 0>` (kind = `dm` 또는 `room`)
  - **서명** = ECDSA-SHA256(`v3|<kind>|<cid>|<from>|<at>|<kv 또는 0>|<iv>|<ct>`)
    - 형식은 **r‖s 64바이트(P1363)**다. Java/Android는 DER이므로 변환해야 한다.
    - 확인에는 보낸 사람의 `pub/<from>.s`를 쓴다.
- **풀린 내용:** `{t: 글, f: {name, asset, size, type} | null, k: 업무 과제 id, r: 답장}`
- **톡방 키:**
  - `keys[kv][<내 uid>] = {iv, ct}`를 방장과 나의 1:1 키로 AES-GCM 복호화(AAD 없음)하면 32바이트 방 키가 나온다.
  - 방장이 감싼 키만 받아들인다.
- **확인:** `app/src/test/…/E2eCryptoTest.kt`, `tools/e2e-vector.mjs`, `tools/e2e-verify.mjs`

## 7. 의뢰인 조회 `track/<key>/…`

`track/<key>` 문서 자체는 만들지 않는다.

- **`chat/<id>`:** `{from:'staff'|'client', text(≤1000), uid(직원만), at, re?}`
- **`files/<id>`:** `{name, asset, size, type, from, uid, at, bx?, keep?, dlC?, dlS?}`
  - `dlC`: 의뢰인이 받은 시각
  - `dlS`: 사무소가 받은 시각
- **`info/read`:** `{c: 의뢰인이 읽은 시각, s: 사무소가 읽은 시각}`
- **`info/main`:** 사건 요약. 웹 `syncTrack`이 쓴다.
- **사무소에서 새 소식 판단:**
  - 대화: 의뢰인 메시지의 `at`이 max(읽음 위치, 사건 `seenAt`)보다 늦다.
  - 파일: 받은 지 24시간 안이고 `dlS`가 없다.

## 8. 홈 "오늘" 계산(웹 미니 캘린더)

- **`calMap` 재료:**
  - `events`: 날짜·제목이 있는 것. 지운 상담, 취소·숨김 회의는 뺀다.
  - 사건: 예전 칸 `due`(`stage<3`), `s4Dues`(지금 단계 기한, 서류 요청 기한, 보정 기한, 채권자집회, 면책 기한)
  - 업무 과제: 보관·완료가 아니고, `due`가 있고, 내가 맡은 사람·만든 사람·승인자인 것
- **웹 업무판 "오늘"(`wsTdItems`):**
  - 오늘 내 상담
  - 오늘 기한인 내 업무
  - 일정(상담 일정 제외)
  - 수임료 분납일
  - 내 사건의 단계 기한

## 9. 확인이 더 필요한 것

- `doc_merge`가 `null`을 다루는 방식(키를 지우는지, `null`로 두는지)
- 채널 멘션 저장 형식, 사건방 참여자 규칙
- 상담의 `approvedAt`, 사건의 `pending`·`isNew`·`source:'online'`: 읽기는 하지만 지금 코드에서는 쓰지 않는 예전 칸으로 보인다
