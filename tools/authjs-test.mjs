// 在 Node 里运行电视上的 auth.js（浏览器对象用最简替身），测试网页端授权流程。
// 用法：node tools/authjs-test.mjs <二维码里的完整网址>
import { writeFileSync } from 'node:fs';
import { execSync } from 'node:child_process';

const BASE = 'http://localhost:16688';
const log = (...a) => console.log(new Date().toISOString().slice(11, 19), ...a);
const sleep = ms => new Promise(r => setTimeout(r, ms));
const store = new Map();
globalThis.localStorage = { getItem: k => store.get(k) ?? null, setItem: (k, v) => store.set(k, v), removeItem: k => store.delete(k) };
globalThis.history = { replaceState: (_s, _t, url) => { globalThis.location.search = ''; globalThis.location.hash = ''; log('地址栏改为', url); } };
const realFetch = fetch;
globalThis.fetch = (url, opts) => realFetch(BASE + url, opts);

const qr = new URL(process.argv[2]);
globalThis.location = { pathname: '/', search: qr.search, hash: qr.hash, reload: () => log('页面刷新') };

writeFileSync(new URL('./.auth.mjs', import.meta.url), await (await realFetch(`${BASE}/web/auth.js`)).text());
const auth = await import('./.auth.mjs');

// 1. 扫码进入：用配对码换令牌，地址栏里的配对码被清掉
const t1 = await auth.authorize(() => log('✗ 不应等待电视确认'));
log(t1 ? '✓ 扫码得到令牌' : '✗ 没有令牌', '；地址栏 hash =', JSON.stringify(location.hash));

// 2. 再次打开（令牌已存）：直接通过，不再配对
const t2 = await auth.authorize(() => log('✗ 不应等待电视确认'));
log(t1 === t2 ? '✓ 再次打开沿用本地令牌' : '✗ 令牌变了');

// 3. 带令牌调接口
log((await auth.api('/api/whoami')).ok ? '✓ api() 自动带上令牌' : '✗ api() 请求失败');

// 4. 手动输入地址（没有令牌、没有配对码）：等待电视确认，电视上按 OK 允许
auth.forget();
location.hash = '';
let waited = false;
const p = auth.authorize(() => { waited = true; });
await sleep(1500);
execSync('adb shell input keyevent DPAD_CENTER', { env: process.env });
const t3 = await p;
log(waited && t3 ? '✓ 手动进入：显示等待，电视允许后得到令牌' : '✗ 手动进入流程不对');
process.exit(0);
