// 用 Node 跑真正的 link.js（从电视上下载），测试电视端重启后能否自动重连
import { execSync } from 'node:child_process';
import { writeFileSync } from 'node:fs';

const log = (...a) => console.log(new Date().toISOString().slice(11, 19), ...a);
const sleep = ms => new Promise(r => setTimeout(r, ms));

// 用法：node tools/link-test.mjs <设备令牌>
globalThis.location = { host: 'localhost:16688' };
globalThis.document = { visibilityState: 'visible', addEventListener() {} };
globalThis.localStorage = { getItem: () => process.argv[2], setItem() {}, removeItem() {} };
// link.js 以 './auth.js' 引用授权模块，把它也下载到同一目录
writeFileSync(new URL('./auth.js', import.meta.url), await (await fetch('http://localhost:16688/web/auth.js')).text());

const src = await (await fetch('http://localhost:16688/web/link.js')).text();
writeFileSync(new URL('./.link.mjs', import.meta.url), src);
const { connect } = await import('./.link.mjs');

let ups = 0;
connect(s => log('状态 clients =', s.clients), c => { log(c ? '已连接' : '已断开'); if (c) ups++; });
await sleep(1500);

log('强行停止并重新打开 BB Cast');
execSync('adb shell am force-stop com.bbcast.tv && adb shell am start -n com.bbcast.tv/.MainActivity', { env: process.env });
const t0 = Date.now();
while (ups < 2 && Date.now() - t0 < 30000) await sleep(500);
log(ups >= 2 ? `重连成功，用时 ${Math.round((Date.now() - t0) / 1000)} 秒` : '30 秒内没有重连');
process.exit(0);
