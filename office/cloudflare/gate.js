/* 센텀 인트라넷 주소의 기기 확인 관문 (Cloudflare Worker. 아래 두 주소는 운영용 판을 묶을 때 운영 주소로 바뀐다. v232 · 인트라넷 주소만 맡게 v234 · 로그인할 때 기기 확인 v236)
   · 화면 파일은 Cloudflare가 그대로 내준다. 맨 앞 주소(/)만 이 코드를 거친다: 어느 주소로 왔는지 가르고, http로 오면 https로 넘긴다.
   · test-device.centumlaw.kr 로 오면 이 컴퓨터가 낸 기기 인증서를 읽어 알려 준다. 우리 계정에서 만든 것인지는 Cloudflare가 확인해서 넘겨준다.
   · 로그인할 때 화면이 /check?n=<번호>(화면 안에서) 또는 /go?n=<번호>(다녀오기)로 물으면, 확인한 기기 번호에 도장을 찍어 준다(v236).
     승인된 기기인지 정하는 것은 여기가 아니라 서울 Supabase다(auth-admin 함수가 도장을 확인 → 20261228_security_5.sql의 device_seen).
   · 도장 찍는 열쇠 말고는 저장하는 것 없음. 로그인 정보와 의뢰인 자료는 이 길로 지나가지 않는다(화면이 서울 Supabase와 바로 주고받음). */
const SITE = 'test-office.centumlaw.kr'; /* 인트라넷. 홈페이지와 의뢰인 조회는 이 관문을 거치지 않는다 */
const GATE = 'test-device.centumlaw.kr';

/* 이 요청에 딸려 온 기기 인증서. state: ok(확인됨) · none(없음) · revoked(폐기됨) · bad(우리 것이 아니거나 읽을 수 없음) */
function device(req) {
  const a = (req.cf && req.cf.tlsClientAuth) || {};
  if (a.certPresented !== '1') return { state: 'none' };
  if (a.certRevoked === '1') return { state: 'revoked' };
  if (a.certVerified !== 'SUCCESS') return { state: 'bad', why: String(a.certVerified || '').slice(0, 120) };
  const m = /(?:^|[,/]\s*)CN\s*=\s*([^,/]+)/.exec(a.certSubjectDN || a.certSubjectDNRFC2253 || '');
  if (!m) return { state: 'bad', why: 'no device id' };
  return { state: 'ok', id: m[1].trim(), until: a.certNotAfter || '' };
}

/* 크롬 · 엣지 · 웨일은 HTTP/3으로 접속하면 기기 인증서를 내지 못한다(그 기능이 없음. 사파리는 HTTP/2로 와서 됐다). 421로 답하면 브라우저가 스스로 HTTP/2로 다시 접속해 인증서를 낸다(2026-12-28 대표 맥북 크롬) */
const viaH3 = (req) => /^(HTTP\/3|h3)/i.test(String((req.cf && req.cf.httpProtocol) || '')) && device(req).state === 'none';
async function again(req, env, u) {
  const r = u.pathname === '/check' ? await checkJson(req, env, u) : page('no', '<h1>한 번만 다시 열어 주세요</h1><p class="sub">지금 접속한 방식으로는 이 브라우저가 기기 인증서를 낼 수 없습니다. 인터넷 창을 모두 닫았다가 다시 열면 확인합니다.</p>' + (u.pathname === '/go' ? `<a class="b" href="https://${SITE}/">인트라넷으로 돌아가기</a>` : ''));
  const h = new Headers(r.headers); h.set('alt-svc', 'clear');
  return new Response(r.body, { status: r.status === 200 ? 421 : r.status, headers: h });
}

/* ── 확인 도장(v236) ── 표준 모양(JWT, ES256). 서버가 그 로그인에만 준 한 번짜리 번호(nonce)와 기기 번호(sub)를 담고 2분 뒤에는 쓸 수 없다.
   열쇠는 이 보관소(Durable Object)가 처음 쓸 때 스스로 만들어 여기에만 둔다. 사람 · 저장소 · 설정 화면 어디에도 나오지 않고, 밖으로 나가는 것은 맞춰 볼 때 쓰는 공개 열쇠(/key)뿐이다. */
const EC = { name: 'ECDSA', namedCurve: 'P-256' }, NONCE = /^[0-9a-f]{64}$/;
const b64u = (b) => btoa(String.fromCharCode(...new Uint8Array(typeof b === 'string' ? new TextEncoder().encode(b) : b))).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
export class Seal {
  constructor(state) { this.state = state; this.got = null; }
  key() {
    return this.got || (this.got = this.state.blockConcurrencyWhile(async () => {
      let k = await this.state.storage.get('key');
      if (!k) {
        const p = await crypto.subtle.generateKey(EC, true, ['sign', 'verify']), o = await crypto.subtle.exportKey('jwk', p.publicKey), kid = crypto.randomUUID().slice(0, 8);
        k = { kid, mine: await crypto.subtle.exportKey('jwk', p.privateKey), open: { kty: o.kty, crv: o.crv, x: o.x, y: o.y, kid, alg: 'ES256', use: 'sig' } };
        await this.state.storage.put('key', k);
      }
      return { kid: k.kid, open: k.open, sign: await crypto.subtle.importKey('jwk', k.mine, EC, false, ['sign']) };
    }).catch((e) => { this.got = null; throw e; }));
  }
  async fetch(req) {
    const k = await this.key();
    if (req.method === 'GET') return Response.json({ keys: [k.open] });
    const t = b64u(JSON.stringify({ alg: 'ES256', typ: 'JWT', kid: k.kid })) + '.' + b64u(await req.text());
    return new Response(t + '.' + b64u(await crypto.subtle.sign({ name: 'ECDSA', hash: 'SHA-256' }, k.sign, new TextEncoder().encode(t))));
  }
}
const seal = (env) => env.SEAL.get(env.SEAL.idFromName('1'), { locationHint: 'apac' });
/* 확인된 기기에만 찍는다. 번호가 없거나 기기가 확인되지 않았으면 빈 글자 */
async function stamp(env, d, n) {
  if (d.state !== 'ok' || !NONCE.test(n || '') || !/^[0-9A-Za-z-]{8,80}$/.test(d.id)) return '';
  const now = Math.floor(Date.now() / 1000), z = Math.floor(new Date(d.until).getTime() / 1000);
  try { const r = await seal(env).fetch('https://seal/', { method: 'POST', body: JSON.stringify({ iss: 'https://' + GATE, sub: d.id, nonce: n, until: z || 0, iat: now, exp: now + 120 }) }); return r.ok ? await r.text() : ''; } catch (e) { console.error('도장', e && e.message); return ''; }
}
let KEYS = '', keysAt = 0;
const KEEP = 300000; // 공개 열쇠는 5분만 기억한다(보관소를 부르는 횟수를 줄이면서, 열쇠를 바꾸면 곧 따라가게)
async function keys(env) {
  try { if (Date.now() - keysAt > KEEP) { KEYS = await (await seal(env).fetch('https://seal/')).text(); keysAt = Date.now(); } } catch (e) { console.error('공개 열쇠', e && e.message); }
  return new Response(KEYS || '{"keys":[]}', { status: KEYS ? 200 : 503, headers: { 'content-type': 'application/json', 'cache-control': 'no-store', 'x-content-type-options': 'nosniff' } });
}
/* 화면 안에서 되지 않는 브라우저를 위한 길: 이 주소에 잠깐 들렀다가 인트라넷으로 돌아간다. 도장은 주소의 # 뒤에 실어 이 기기의 화면에만 전한다(서버로 보내지지 않음) */
async function go(req, env, u) {
  const d = device(req), t = await stamp(env, d, u.searchParams.get('n'));
  return new Response(null, { status: 302, headers: { location: `https://${SITE}/#dev=${t || (d.state === 'ok' ? 'fail' : d.state)}`, 'cache-control': 'no-store', 'referrer-policy': 'no-referrer' } });
}

const esc = (s) => String(s == null ? '' : s).replace(/[&<>"']/g, (c) => '&#' + c.charCodeAt(0) + ';');
const tail = (id) => String(id || '').replace(/[^0-9a-z]/gi, '').slice(-6).toUpperCase(); /* 「직원 관리」의 기기 번호와 같은 모양 */
const when = (d) => { const t = d ? new Date(d) : new Date(); return isNaN(t) ? '' : new Intl.DateTimeFormat('ko-KR', { timeZone: 'Asia/Seoul', dateStyle: 'long', ...(d ? {} : { timeStyle: 'short' }) }).format(t); };

const CSS = `*{box-sizing:border-box}body{margin:0;min-height:100vh;display:grid;place-items:center;padding:24px 16px;background:#f6f1eb;color:#1f1712;font:16px/1.65 "Apple SD Gothic Neo","Malgun Gothic",system-ui,sans-serif;word-break:keep-all}
main{width:100%;max-width:460px;background:#fff;border:1px solid #e9e1d9;border-radius:14px;padding:28px 26px}
h1{margin:0 0 6px;font-size:22px;line-height:1.35}p{margin:0 0 14px}.sub{color:#5a4637}.ok h1{color:#2c6b45}.no h1{color:#a33d26}
dl{margin:18px 0 0;border-top:1px solid #e9e1d9}dl div{display:flex;justify-content:space-between;gap:16px;padding:10px 0;border-bottom:1px solid #e9e1d9}dt{color:#5a4637}dd{margin:0;font-weight:600;text-align:right;font-variant-numeric:tabular-nums}
ol{margin:0;padding-left:20px}li{margin:0 0 8px}a.b{display:block;margin-top:20px;padding:12px 16px;border-radius:10px;background:#1f1712;color:#fff;text-align:center;text-decoration:none}a.b:focus-visible{outline:3px solid #c9a264;outline-offset:2px}
small{display:block;margin-top:18px;color:#7b6a5c;font-size:13px;overflow-wrap:anywhere}`;

function page(cls, inner, script) {
  const nonce = script ? crypto.randomUUID().replace(/-/g, '') : '';
  return new Response(`<!doctype html><html lang="ko"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><meta name="robots" content="noindex"><title>기기 확인 (시험)</title><style>${CSS}</style></head><body><main id="m" class="${cls}">${inner}</main>${script ? `<script nonce="${nonce}">${script}</script>` : ''}</body></html>`, {
    headers: {
      'content-type': 'text/html; charset=utf-8', 'cache-control': 'no-store', 'x-content-type-options': 'nosniff', 'referrer-policy': 'no-referrer', 'x-robots-tag': 'noindex',
      'content-security-policy': `default-src 'none'; style-src 'unsafe-inline'; base-uri 'none'; form-action 'none'; frame-ancestors 'none'` + (script ? `; script-src 'nonce-${nonce}'; connect-src https://${GATE}` : ''),
    },
  });
}

/* 기기 확인 주소를 직접 연 화면 */
function gatePage(req) {
  const d = device(req), next = `<a class="b" href="https://${SITE}/_device">인트라넷 화면 안에서도 되는지 보기</a>`;
  if (d.state === 'ok') return page('ok', `<h1>확인되었습니다</h1><p class="sub">이 기기에서 사무소 기기 인증서를 찾았습니다.</p><dl><div><dt>기기 번호</dt><dd>${esc(tail(d.id))}</dd></div><div><dt>인증서 만료일</dt><dd>${esc(when(d.until))}</dd></div><div><dt>확인한 때</dt><dd>${esc(when())}</dd></div></dl>${next}<small>${esc(d.id)}</small>`);
  if (d.state === 'revoked') return page('no', '<h1>사용이 중지된 기기입니다</h1><p>이 기기의 인증서는 폐기되었습니다. 다시 쓰려면 대표에게 문의해 주세요.</p>');
  if (d.state === 'bad') return page('no', `<h1>인증서를 확인하지 못했습니다</h1><p>기기 인증서가 왔지만 사무소에서 만든 것이 아니거나 읽을 수 없습니다.</p><small>${esc(d.why)}</small>`);
  return page('no', `<h1>등록되지 않은 기기입니다</h1><p class="sub">이 기기에서 사무소 기기 인증서를 찾지 못했습니다.</p><ol><li>Cloudflare 앱을 설치하고 사무소 이름으로 로그인했는지 확인합니다.</li><li>인증서를 고르는 창에서 「취소」를 눌렀다면, 인터넷 창을 모두 닫았다가 다시 엽니다.</li></ol><small>${esc(when())}</small>`);
}

/* 인트라넷과 같은 주소에서 연 화면이 기기 확인 주소에 물어볼 수 있는지 보는 시험 */
const TRY = `var m=document.getElementById('m');function put(c,t,p,b){m.className=c;m.textContent='';[['h1',t],['p',p]].forEach(function(x){var e=document.createElement(x[0]);e.textContent=x[1];m.appendChild(e)});if(b){var a=document.createElement('a');a.className='b';a.href='https://${GATE}/';a.textContent='기기 확인 화면 열기';m.appendChild(a)}}
fetch('https://${GATE}/check',{credentials:'include',cache:'no-store'}).then(function(r){return r.json()}).then(function(d){if(d.state==='ok')put('ok','인트라넷 화면 안에서도 확인됩니다','기기 번호 '+d.no);else put('no','화면 안에서는 확인되지 않았습니다',d.state==='revoked'?'사용이 중지된 기기입니다.':'기기 인증서를 받지 못했습니다. 아래 화면에서는 확인되는지 봐 주세요.',true)}).catch(function(e){put('no','기기 확인 주소에 연결하지 못했습니다',String(e&&e.message||e),true)})`;

async function checkJson(req, env, u) {
  const d = device(req), from = req.headers.get('origin'), h = { 'content-type': 'application/json; charset=utf-8', 'cache-control': 'no-store', 'x-content-type-options': 'nosniff', vary: 'Origin' };
  if (from && from !== 'https://' + SITE) return new Response('{"state":"denied"}', { status: 403, headers: h });
  if (from) { h['access-control-allow-origin'] = from; h['access-control-allow-credentials'] = 'true'; }
  const t = await stamp(env, d, u.searchParams.get('n'));
  return new Response(JSON.stringify({ state: d.state, no: d.state === 'ok' ? tail(d.id) : '', ...(t ? { t } : {}) }), { headers: h });
}

export default {
  async fetch(req, env) {
    const u = new URL(req.url), gate = u.hostname === GATE;
    if (u.protocol === 'http:' && (gate || u.hostname === SITE)) { u.protocol = 'https:'; return Response.redirect(u.href, 301); }
    if (req.method !== 'GET' && req.method !== 'HEAD') return new Response('', { status: 405, headers: { allow: 'GET, HEAD' } });
    if (gate && u.pathname === '/key') return keys(env);
    if (gate && viaH3(req)) return again(req, env, u);
    if (gate) return u.pathname === '/' ? gatePage(req) : u.pathname === '/check' ? checkJson(req, env, u) : u.pathname === '/go' ? go(req, env, u) : Response.redirect(`https://${GATE}/`, 302);
    if (u.pathname === '/_device') return page('', '<h1>확인하는 중입니다</h1><p class="sub">인증서를 고르는 창이 뜨면 하나를 골라 「확인」을 눌러 주세요.</p>', TRY);
    return env.ASSETS.fetch(req);
  },
};
