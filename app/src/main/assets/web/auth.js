// 设备授权：拿到本设备的令牌后，所有接口和实时连接都带上它。
// 每个请求都带 X-BB-Lang：电视按网页的语言返回文字（i18n.js）
import { LANG } from './i18n.js';

const KEY = 'bbcast-token';
const CID_KEY = 'bbcast-cid';
const CID_COOKIE = 'bbcast_cid';
let token = localStorage.getItem(KEY);

function readCookie(name) {
  if (typeof document === 'undefined' || !document.cookie) return null;
  const m = document.cookie.match(new RegExp('(?:^|; )' + name + '=([^;]*)'));
  return m ? decodeURIComponent(m[1]) : null;
}
function writeCookie(name, value, maxAge = 31536000) {
  if (typeof document === 'undefined') return;
  document.cookie = `${name}=${encodeURIComponent(value)}; Path=/; Max-Age=${maxAge}; SameSite=Lax`;
}
function clientId() {
  let cid = localStorage.getItem(CID_KEY) || readCookie(CID_COOKIE);
  if (!cid) {
    const buf = new Uint8Array(12);
    if (typeof crypto !== 'undefined' && crypto.getRandomValues) crypto.getRandomValues(buf);
    else for (let i = 0; i < buf.length; i++) buf[i] = Math.floor(Math.random() * 256);
    cid = Array.from(buf, b => b.toString(16).padStart(2, '0')).join('');
  }
  localStorage.setItem(CID_KEY, cid);
  writeCookie(CID_COOKIE, cid);
  return cid;
}

function save(t) {
  token = t;
  localStorage.setItem(KEY, t);
  writeCookie('bbcast_token', t);
  return t;
}

// 令牌失效（设备被电视移除、二维码重新生成）：清掉本地与 Cookie 后重新走授权流程
export function forget() {
  token = null;
  localStorage.removeItem(KEY);
  writeCookie('bbcast_token', '', 0);
}

async function post(url, body) {
  const r = await fetch(url, { method: 'POST', body: body && JSON.stringify(body), headers: { 'X-BB-Lang': LANG } });
  return { ok: r.ok, body: await r.json() };
}

function readPairingKey() {
  const search = typeof location.search === 'string' ? location.search.slice(1) : '';
  const hash = typeof location.hash === 'string' ? location.hash.slice(1) : '';
  return new URLSearchParams(search).get('k') || new URLSearchParams(hash).get('k');
}

// 依次尝试：本地/Cookie 已有令牌（先确认没被移除）→ 扫码带来的配对码（?k= 或旧 #k=）→ 请电视上的人允许（最多等 60 秒）。
// onWaiting：开始等待电视确认时调用；失败时抛出带原因的错误
export async function authorize(onWaiting) {
  const key = readPairingKey();
  if (key) {
    // 配对码不留在地址栏和浏览历史里
    history.replaceState(null, '', location.pathname);
  }
  // 即使 localStorage 被清，服务端也会校验持久化 Cookie；有效时直接复用旧设备不重复配对
  const cookieToken = readCookie('bbcast_token');
  const candidate = token || cookieToken;
  if (candidate) {
    const r = await fetch('/api/whoami', { headers: { 'X-BB-Token': candidate } });
    if (r.ok) {
      const info = await r.json();
      return save(info.token || candidate);
    }
    if (r.status !== 401) throw new Error(await r.text());
    forget();
  }
  const cid = clientId();
  if (key) {
    const r = await post('/api/pair', { key, clientId: cid });
    if (r.ok) return save(r.body.token);
    // 二维码已失效（电视上重新生成过）：改为请电视上的人允许
  }
  onWaiting();
  const r = await post('/api/pair/request', { clientId: cid });
  if (r.ok) return save(r.body.token);
  // denied：电视上点了拒绝或 60 秒没人操作（其他原因如“请稍后再试”直接显示）
  throw Object.assign(new Error(r.body.reason), { denied: r.body.denied });
}

// 带令牌的 fetch；返回 401 说明令牌已失效，清掉后刷新页面重新授权
export async function api(url, opts = {}) {
  const r = await fetch(url, { ...opts, headers: { ...opts.headers, 'X-BB-Token': token, 'X-BB-Lang': LANG } });
  if (r.status === 401) { forget(); location.reload(); }
  return r;
}

// 无法加请求头的场景（WebSocket、下载链接）用网址参数传令牌
export function tokenQuery() { return `t=${encodeURIComponent(token)}`; }
