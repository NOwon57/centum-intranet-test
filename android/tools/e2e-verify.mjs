// 앱(E2eCrypto.seal)이 만든 메시지를 웹과 같은 코드로 확인한다.
// 실행: node tools/e2e-verify.mjs <vector.json> <app-message.json>
import { readFileSync } from 'node:fs';
const { subtle } = globalThis.crypto;
const ECDH = { name: 'ECDH', namedCurve: 'P-256' }, ECDSA = { name: 'ECDSA', namedCurve: 'P-256' }, SIGN = { name: 'ECDSA', hash: 'SHA-256' };
const enc = (s) => new TextEncoder().encode(s), ub64 = (s) => new Uint8Array(Buffer.from(s, 'base64'));
const aadOf = (kind, cid, m) => enc(['v3', kind, cid, m.from, m.at, m.kv || 0].join('|'));
const sigOf = (kind, cid, m) => enc(['v3', kind, cid, m.from, m.at, m.kv || 0, m.iv, m.ct].join('|'));
const v = JSON.parse(readFileSync(process.argv[2], 'utf8')), m = JSON.parse(readFileSync(process.argv[3], 'utf8'));
const pub = (j) => ({ kty: j.kty, crv: j.crv, x: j.x, y: j.y, ext: true });
const key = await subtle.deriveKey({ name: 'ECDH', public: await subtle.importKey('jwk', pub(v.B.pub), ECDH, false, []) },
  await subtle.importKey('jwk', v.A.priv, ECDH, false, ['deriveKey']), { name: 'AES-GCM', length: 256 }, false, ['decrypt']);
const ver = await subtle.importKey('jwk', pub(v.B.spub), ECDSA, false, ['verify']);
if (!(await subtle.verify(SIGN, ver, ub64(m.sg), sigOf('dm', v.dm.cid, m)))) { console.error('서명 불일치'); process.exit(1); }
const body = JSON.parse(new TextDecoder().decode(await subtle.decrypt({ name: 'AES-GCM', iv: ub64(m.iv), additionalData: aadOf('dm', v.dm.cid, m) }, key, ub64(m.ct))));
console.log('웹 방식으로 확인됨:', body.t);
