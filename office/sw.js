const SB_URL = 'https://tgnzmwvfvackjldwngxn.supabase.co';
const SB_KEY = 'eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJpc3MiOiJzdXBhYmFzZSIsInJlZiI6InRnbnptd3ZmdmFja2psZHduZ3huIiwicm9sZSI6ImFub24iLCJpYXQiOjE3OTI2NzY1NDEsImV4cCI6MjEwODI1MjU0MX0.YgpXVAHXFibMACKUxGV6UegoZMvTFwSFma_xkdjYHQU';
const BASE = new URL(self.registration.scope).pathname;
const PFX = BASE + '_blob/';
const CACHE = 'sbx-blobs-v3';
let TOKEN = null;
self.addEventListener('install', () => self.skipWaiting());
self.addEventListener('activate', (e) => e.waitUntil(caches.keys().then((ks) => Promise.all(ks.filter((k) => /^sbx-blobs-/.test(k) && k !== CACHE).map((k) => caches.delete(k)))).then(() => self.clients.claim())));
self.addEventListener('message', (e) => {
const m = e.data || {};
if (m.type === 'claim') self.clients.claim();
else if ((m.type === 'token')) TOKEN = m.token || null;
else if (m.type === 'logout') { TOKEN = null; ; caches.delete(CACHE); }
else if (m.type === 'forget' && /^[0-9a-f]{32}$/.test(m.id || '')) caches.open(CACHE).then((c) => c.delete(PFX + m.id));
});
async function askToken() {
const cs = await self.clients.matchAll({ type: 'window', includeUncontrolled: true });
return new Promise((res) => {
let left = cs.length, to = setTimeout(() => res(null), left ? 6000 : 0);
cs.forEach((c) => {
const mc = new MessageChannel();
mc.port1.onmessage = (ev) => {
const d = ev.data || {};
clearTimeout(to); if (d.token || !--left) res(d.token || null); else to = setTimeout(() => res(null), 1500);
};
c.postMessage({ type: 'token?' }, [mc.port2]);
});
});
}
async function ticket(id, t) {
try {
const r = await fetch(SB_URL + '/rest/v1/rpc/blob_ticket', { method: 'POST', headers: { 'Content-Type': 'application/json', Authorization: 'Bearer ' + t, apikey: SB_KEY }, body: JSON.stringify({ p_id: id }) });
return r.ok ? await r.json() : '';
} catch (e) { return ''; }
}
async function pullStaff(id) {
const pull = (t) => fetch(SB_URL + '/storage/v1/object/authenticated/blobs/' + id, { headers: { Authorization: 'Bearer ' + t, apikey: SB_KEY }, cache: 'no-store' });
let tk = '';
const take = async (t) => { const [x, k] = await Promise.all([pull(t), ticket(id, t)]); tk = k; return k === 'ok' && !x.ok ? pull(t) : x; };
const t = TOKEN || (TOKEN = await askToken());
let r = t ? await take(t) : null;
if (r && !r.ok && r.status !== 404 && tk !== 'no') { TOKEN = await askToken(); r = TOKEN ? await take(TOKEN) : null; }
return { r, tk };
}
async function getBlob(id) {
;
const cache = await caches.open(CACHE);
const hit = await cache.match(PFX + id);
if (hit) return hit;
let r = null, tk = '';
; ({ r, tk } = await pullStaff(id));
if ((tk === 'no')) return new Response('신분증 사진은 담당자와 대표만 볼 수 있습니다.', { status: 403, headers: { 'Content-Type': 'text/plain; charset=utf-8', 'Cache-Control': 'no-store' } });
if (!r) return new Response('로그인이 필요합니다.', { status: 401, headers: { 'Content-Type': 'text/plain; charset=utf-8' } });
if (!r.ok) return new Response('파일을 찾을 수 없습니다.', { status: 404, headers: { 'Content-Type': 'text/plain; charset=utf-8' } });
const type = r.headers.get('Content-Type') || 'application/octet-stream';
const body = await r.blob();
if ((tk === 'ok')) return new Response(body, { status: 200, headers: { 'Content-Type': type, 'Cache-Control': 'no-store' } });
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