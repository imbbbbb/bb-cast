// 实时连接测试：多页面计数、状态推送、假死客户端被清理、link.js 自动重连
import { spawn, execSync } from 'node:child_process';

// 用法：node tools/ws-test.mjs <设备令牌>（令牌可用 authjs-test.mjs 扫码得到，或在测试页的 localStorage 里查看）
const URL = `ws://localhost:16688/ws?t=${process.argv[2]}`;
const log = (...a) => console.log(new Date().toISOString().slice(11, 19), ...a);
const sleep = ms => new Promise(r => setTimeout(r, ms));
const adb = cmd => execSync(`adb shell ${cmd}`, { env: process.env }).toString().trim();

function client(name) {
  const ws = new WebSocket(URL);
  const states = [];
  ws.onmessage = e => { const s = JSON.parse(e.data); states.push(s); log(name, '收到', JSON.stringify(s)); };
  return { ws, states, opened: new Promise(r => (ws.onopen = r)) };
}
const last = c => c.states[c.states.length - 1];

const a = client('A');
await a.opened; await sleep(500);
log('1. A 连上后 clients =', last(a).clients);

const b = client('B');
await b.opened; await sleep(500);
log('2. B 连上后 A 看到 clients =', last(a).clients);

b.ws.close(); await sleep(800);
log('3. B 断开后 A 看到 clients =', last(a).clients);

adb('ime set com.google.android.inputmethod.latin/com.android.inputmethod.latin.LatinIME');
await sleep(3000);
log('4. 切换输入法后 A 看到 imeIsOurs =', last(a).imeIsOurs, 'imeName =', last(a).imeName);
adb('ime set com.bbcast.tv/.BbIme'); await sleep(3000);
log('   切回后 imeIsOurs =', last(a).imeIsOurs);

// 假死客户端：另起一个进程连上后 SIGSTOP，它不再回应 ping
const zombie = spawn(process.execPath, ['-e', `const w=new WebSocket('${URL}');w.onopen=()=>console.log('open');setInterval(()=>{},1000)`]);
await new Promise(r => zombie.stdout.once('data', r));
await sleep(500);
log('5. 假死客户端连上后 clients =', last(a).clients);
zombie.kill('SIGSTOP');
const t0 = Date.now();
while (last(a).clients > 1 && Date.now() - t0 < 60000) await sleep(1000);
log('   暂停后', Math.round((Date.now() - t0) / 1000), '秒，clients =', last(a).clients);
zombie.kill('SIGKILL');
a.ws.close();
