// 웹 인트라넷(index.html)의 암호화 코드와 같은 방식으로 시험용 메시지를 만든다.
// 앱의 E2eCrypto가 이것을 풀 수 있으면 웹 ↔ 앱 형식이 맞는 것이다.
// 실행: node tools/e2e-vector.mjs > app/src/test/resources/e2e-vector.json
const { subtle } = globalThis.crypto;
const ECDH = { name: 'ECDH', namedCurve: 'P-256' }, ECDSA = { name: 'ECDSA', namedCurve: 'P-256' }, SIGN = { name: 'ECDSA', hash: 'SHA-256' };
const b64 = (buf) => Buffer.from(new Uint8Array(buf)).toString('base64');
const enc = (s) => new TextEncoder().encode(s);
// index.html: aadOf / sigOf
const aadOf = (kind, cid, m) => enc(['v3', kind, cid, m.from, m.at, m.kv || 0].join('|'));
const sigOf = (kind, cid, m) => enc(['v3', kind, cid, m.from, m.at, m.kv || 0, m.iv, m.ct].join('|'));

async function user() {
  const kp = await subtle.generateKey(ECDH, true, ['deriveKey']);
  const sp = await subtle.generateKey(ECDSA, true, ['sign', 'verify']);
  return { priv: await subtle.exportKey('jwk', kp.privateKey), pub: await subtle.exportKey('jwk', kp.publicKey),
    spriv: await subtle.exportKey('jwk', sp.privateKey), spub: await subtle.exportKey('jwk', sp.publicKey), _sp: sp.privateKey, _kp: kp.privateKey };
}
// index.html: aesFor
const aesFor = async (me, peerPubJwk) => subtle.deriveKey({ name: 'ECDH', public: await subtle.importKey('jwk', peerPubJwk, ECDH, false, []) }, me._kp, { name: 'AES-GCM', length: 256 }, true, ['encrypt', 'decrypt']);
// index.html: sealMsg
async function sealMsg(me, uid, key, kind, cid, kv, obj, at) {
  const iv = crypto.getRandomValues(new Uint8Array(12)), m = { from: uid, at }; if (kv) m.kv = kv;
  m.iv = b64(iv); m.ct = b64(await subtle.encrypt({ name: 'AES-GCM', iv, additionalData: aadOf(kind, cid, m) }, key, enc(JSON.stringify(obj))));
  m.sg = b64(await subtle.sign(SIGN, me._sp, sigOf(kind, cid, m))); return m;
}

const A = await user(), B = await user();
const ua = 'aaaaaaaa-0000-4000-8000-000000000001', ub = 'bbbbbbbb-0000-4000-8000-000000000002';
const pid = [ua, ub].sort().join(':');
const k = await aesFor(A, B.pub);
const dm = await sealMsg(A, ua, k, 'dm', pid, 0, { t: '안녕하세요, 내일 10시 법원 기일입니다.', f: null, k: 'task_01', r: null }, 1764100000123);
// 톡방: A가 방장, 방 키를 A↔B 1:1 키로 감싼다(index.html: wrapFor)
const roomRaw = crypto.getRandomValues(new Uint8Array(32)), wiv = crypto.getRandomValues(new Uint8Array(12));
const wrapped = { iv: b64(wiv), ct: b64(await subtle.encrypt({ name: 'AES-GCM', iv: wiv }, k, roomRaw)) };
const roomKey = await subtle.importKey('raw', roomRaw, { name: 'AES-GCM' }, true, ['encrypt', 'decrypt']);
const rid = ua + ':roomid0000000000001';
const room = await sealMsg(A, ua, roomKey, 'room', rid, 1, { t: '톡방 메시지', f: { name: 'a.pdf', asset: '0123456789abcdef0123456789abcdef', size: 10, type: 'application/pdf' } }, 1764100000456);
const strip = ({ _sp, _kp, ...u }) => u;
console.log(JSON.stringify({ A: { uid: ua, ...strip(A) }, B: { uid: ub, ...strip(B) }, dm: { cid: pid, m: dm }, room: { cid: rid, wrapped, m: room } }, null, 2));
