const SB_URL = 'https://tgnzmwvfvackjldwngxn.supabase.co';
const SB_KEY = 'eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJpc3MiOiJzdXBhYmFzZSIsInJlZiI6InRnbnptd3ZmdmFja2psZHduZ3huIiwicm9sZSI6ImFub24iLCJpYXQiOjE3OTI2NzY1NDEsImV4cCI6MjEwODI1MjU0MX0.YgpXVAHXFibMACKUxGV6UegoZMvTFwSFma_xkdjYHQU';
const TRK_FN = 'swift-endpoint';
const BASE = new URL(self.registration.scope).pathname;
const PFX = BASE + '_blob/';
const CACHE = 'sbx-blobs-v3';
let TOKEN = null;
let SEEN = [];
const keep = (d) => { if (/^[0-9a-f]{40}$/.test(d.key || '')) SEEN = (/^[0-9a-f]{64}$/.test(d.pass || '') ? [{ key: d.key, pass: d.pass }] : []).concat(SEEN.filter((x) => x.key !== d.key)).slice(0, 5); };
self.addEventListener('install', () => self.skipWaiting());
self.addEventListener('activate', (e) => e.waitUntil(caches.keys().then((ks) => Promise.all(ks.filter((k) => /^sbx-blobs-/.test(k) && k !== CACHE).map((k) => caches.delete(k)))).then(() => self.clients.claim())));
self.addEventListener('message', (e) => {
const m = e.data || {};
if (m.type === 'claim') self.clients.claim();
else if ((m.type === 'client')) keep(m);
else if (m.type === 'logout') { TOKEN = null; ; SEEN = []; caches.delete(CACHE); }
else if (m.type === 'forget' && /^[0-9a-f]{32}$/.test(m.id || '')) caches.open(CACHE).then((c) => c.delete(PFX + m.id));
});
async function askKeys() {
const cs = await self.clients.matchAll({ type: 'window', includeUncontrolled: true });
await Promise.all(cs.map((c) => new Promise((res) => {
const mc = new MessageChannel(), to = setTimeout(res, 1500);
mc.port1.onmessage = (ev) => { clearTimeout(to); keep(ev.data || {}); res(); };
c.postMessage({ type: 'token?' }, [mc.port2]);
})));
}
async function pullClient(id) {
let r = null;
for (let turn = 0; turn < 2; turn++) {
if (turn) await askKeys();
for (const k of SEEN) {
const a = await fetch(SB_URL + '/functions/v1/' + TRK_FN, { method: 'POST', headers: { 'Content-Type': 'application/json', apikey: SB_KEY, Authorization: 'Bearer ' + SB_KEY }, body: JSON.stringify({ action: 'url', key: k.key, id, pass: k.pass }) });
const b = a.ok ? await a.json().catch(() => null) : null;
r = b && b.url ? await fetch(b.url) : new Response('', { status: 404 }); if (r.ok) return r;
}
}
return r;
}
async function getBlob(id) {
; { if (!SEEN.length) await askKeys(); if (!SEEN.length) return new Response('조회 화면에서 다시 열어 주세요.', { status: 401, headers: { 'Content-Type': 'text/plain; charset=utf-8', 'Cache-Control': 'no-store' } }); }
const cache = await caches.open(CACHE);
const hit = await cache.match(PFX + id);
if (hit) return hit;
let r = null, tk = '';
; r = await pullClient(id);
;
if (!r) return new Response('로그인이 필요합니다.', { status: 401, headers: { 'Content-Type': 'text/plain; charset=utf-8' } });
if (!r.ok) return new Response('파일을 찾을 수 없습니다.', { status: 404, headers: { 'Content-Type': 'text/plain; charset=utf-8' } });
const type = r.headers.get('Content-Type') || 'application/octet-stream';
const body = await r.blob();
;
const res = new Response(body, { status: 200, headers: { 'Content-Type': type, 'Cache-Control': 'private, max-age=31536000, immutable' } });
try { await cache.put(PFX + id, res.clone()); } catch (e) {}
return res;
}
const OPEN = /^(image\/(jpeg|pjpeg|png|gif|webp|bmp|avif|heic|heif)|application\/pdf|text\/plain|(audio|video)\/[a-z0-9.+-]+)$/;
const INFRAME = /^(document|iframe|frame|embed|object)$/;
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
const ASCODE = /^(script|style|worker|sharedworker|serviceworker|audioworklet|paintworklet|xslt|manifest|font|json)$/;
self.addEventListener('fetch', (e) => {
const u = new URL(e.request.url);
if (u.origin !== self.location.origin || !u.pathname.startsWith(PFX) || e.request.method !== 'GET') return;
if (ASCODE.test(e.request.destination)) { e.respondWith(new Response('', { status: 403 })); return; }
const id = u.pathname.slice(PFX.length);
if (!/^[0-9a-f]{32}$/.test(id)) return;
e.respondWith(getBlob(id).then((r) => guard(r, e.request, id)).catch(() => new Response('파일을 받지 못했습니다.', { status: 502, headers: { 'Content-Type': 'text/plain; charset=utf-8' } })));
});