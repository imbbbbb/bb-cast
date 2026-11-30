// 遥控测试：标准模式、按键没生效时的提示、电源、增强模式（本机 ADB）的连接 / 失败 / 重试 / 切回标准、按键延迟、电视顶部浮标。
// 先 adb forward tcp:16688 tcp:6688，BB Cast 为默认输入法、无障碍已开启、模拟器已打开 USB 调试。
// 第一次跑时 BB Cast 的 ADB 密钥还没被“始终允许”，会走一遍授权框的取消 / 重试 / 用标准模式；之后再跑只测已授权的情况。
// 用法：node tools/remote-test.mjs
import { execSync } from 'node:child_process';
import { mkdirSync } from 'node:fs';

// BROWSER=webkit 用 Safari 内核跑，默认 chromium
const pw = await import('playwright');
const { devices } = pw;
const engine = pw[process.env.BROWSER ?? 'chromium'];
const BASE = 'http://localhost:16688';
const OUT = '/tmp/bb-remote';
mkdirSync(OUT, { recursive: true });
const sleep = ms => new Promise(r => setTimeout(r, ms));
const sh = cmd => execSync(cmd, { env: process.env }).toString().trim();
// 电视遥控器：一次一个键，连发太快会越过列表
const key = (...ks) => ks.forEach(k => { sh(`adb shell input keyevent ${k}`); execSync('sleep 0.4'); });
const tvShot = name => sh(`adb exec-out screencap -p > ${OUT}/${name}.png`);
let failed = 0;
const ok = (cond, msg) => { if (!cond) failed++; console.log(cond ? '✓' : '✗', msg); };
async function until(fn, ms) {
  for (const end = Date.now() + ms; Date.now() < end; await sleep(200)) if (await fn()) return true;
  return false;
}

sh('adb shell ime set com.bbcast.tv/.BbIme');
sh('adb shell am start --activity-clear-top -n com.bbcast.tv/.MainActivity');
await sleep(1500);
tvShot('tv-qr');
const jar = sh(`find ${process.env.HOME}/.gradle/caches/modules-2 -name core-3.5.4.jar | head -1`);
const qr = new URL(sh(`java -cp ${jar} ${new URL('./QrDecode.java', import.meta.url).pathname} ${OUT}/tv-qr.png`));

const browser = await engine.launch();
const p = await (await browser.newContext({ ...devices['iPhone 13'], locale: 'zh-CN' })).newPage();
await p.goto(`${BASE}/${qr.hash}`);
await p.waitForSelector('#app:not([hidden])');
await p.waitForFunction(() => document.querySelector('.ptop .tvname').textContent !== '');
const token = await p.evaluate(() => localStorage.getItem('bbcast-token'));
const api = async (path, method = 'GET') => (await fetch(BASE + path, { method, headers: { 'X-BB-Token': token } }));
const keyLog = async () => (await (await api('/api/state')).json()).keys;
const mode = () => p.textContent('.ptop .mode');
const toast = async () => await p.isVisible('#rtoast') ? `${await p.textContent('#rtoastTitle')} · ${await p.textContent('#rtoastNote')}` : '';
const settingsApp = () => { sh('adb shell am start -a android.settings.SETTINGS'); execSync('sleep 1.5'); };
/** 网页上按 n 次“下”，返回电视端记录的每次处理耗时（ms） */
async function presses(n) {
  const before = (await keyLog()).length;
  for (let i = 0; i < n; i++) { await p.tap('.pad .d'); await sleep(150); }
  await until(async () => (await keyLog()).length >= Math.min(before + n, 200), 5000);
  return (await keyLog()).slice(-n);
}
const p95 = lines => {
  const ms = lines.map(l => +l.match(/ (\d+)ms /)[1]).sort((a, b) => a - b);
  return ms[Math.ceil(ms.length * 0.95) - 1];
};

// 1. 标准模式：网页顶部显示“标准”，方向键走输入法，电视记录按键和耗时
await api('/api/remote/standard', 'POST');
ok(await until(async () => (await mode()) === '标准', 3000), `网页顶部显示遥控方式：${await mode()}`);
settingsApp();
let lines = await presses(20);
ok(lines.every(l => l.includes('DOWN 标准') && !l.includes('✗')), `标准模式按 20 次“下”都生效：${lines.at(-1)}`);
ok(p95(lines) <= 150, `标准模式电视端处理耗时 P95 ${p95(lines)} ms（≤ 150 ms）`);
await p.tap('.pad .d');
await sleep(300);
tvShot('1-badge'); // 顶部浮标“下 · iPhone”，人工核对
await sleep(2600);
tvShot('1-badge-gone'); // 2 秒后淡出

// 2. 标准模式下按键没生效：BB Cast 不是输入法时，菜单键改走无障碍，安卓 13 没有菜单的全局动作 → 网页提示，不能点了没反应
sh('adb shell ime set com.google.android.inputmethod.latin/com.android.inputmethod.latin.LatinIME');
await sleep(1500);
await p.tap('.rk[data-key=MENU]');
ok(await until(async () => (await toast()).startsWith('标准模式下此处不可用'), 3000), `没生效时网页提示：${await toast()}`);
ok((await keyLog()).at(-1).includes('MENU 标准') && (await keyLog()).at(-1).includes('✗'), `电视记录了失败：${(await keyLog()).at(-1)}`);
sh('adb shell ime set com.bbcast.tv/.BbIme');
await sleep(1500);

// 3. 电源：按一次只提示，3 秒内再按才待机
await p.tap('#power');
ok((await toast()).startsWith('再按一次待机'), `按一次电源先提示：${await toast()}`);
await p.tap('#power');
const awake = () => sh('adb shell dumpsys power | grep -m1 mWakefulness=');
ok(await until(() => !awake().includes('Awake'), 5000), `再按一次电视待机：${awake()}`);
key('WAKEUP');
await sleep(2000);
ok(awake().includes('Awake'), '用遥控器唤醒');

// 4. 增强模式（ADB）：在电视设置页用遥控器选“ADB 调试”
function chooseAdb() {
  sh('adb shell am start --activity-clear-top -n com.bbcast.tv/.MainActivity');
  execSync('sleep 1.5');
  key('DPAD_RIGHT', 'DPAD_CENTER'); // 主界面“设置”
  execSync('sleep 1.5');
  key('DPAD_UP', 'DPAD_CENTER', 'DPAD_RIGHT', 'DPAD_RIGHT', 'DPAD_CENTER'); // 导航“遥控方式” → 标准卡片 → “ADB 调试”
}
const authDialog = () => sh('adb shell dumpsys window | grep mCurrentFocus').includes('UsbDebugging');
chooseAdb();
ok(await until(async () => (await mode()) === '增强', 3000), `选 ADB 后网页显示“增强”：${await mode()}`);
if (await until(async () => authDialog(), 10000)) {
  ok((await toast()).startsWith('增强模式正在连接'), `等用户在电视上允许时网页提示：${await toast()}`);
  tvShot('4-auth');
  // 4a. 在授权框上点“取消”：增强模式未连接，网页给出原因和“重试 / 用标准模式”，不自动切回标准
  key('DPAD_DOWN', 'DPAD_CENTER'); // 焦点从“始终允许”往下落在“取消”
  ok(await until(async () => (await toast()).startsWith('增强模式未连接'), 35000), `取消授权后网页提示：${await toast()}`);
  ok(await p.isVisible('#rtoastActions'), '提示里有“重试”“用标准模式”');
  ok((await mode()) === '增强', '没有自动切回标准模式');
  await p.tap('.pad .d');
  await sleep(500);
  ok((await keyLog()).at(-1).includes('✗ 增强模式未连接'), `未连接时按键直接失败：${(await keyLog()).at(-1)}`);
  sh('adb shell am start --activity-clear-top -n com.bbcast.tv/.MainActivity');
  await sleep(1500);
  tvShot('4-tv-error'); // 电视主界面整屏“ADB 调试连不上”，人工核对
  // 4b. 网页“用标准模式”
  await p.tap('#remoteStandard');
  ok(await until(async () => (await mode()) === '标准', 3000), '网页点“用标准模式”后切回标准');
  // 4c. 再选 ADB，取消一次后网页点“重试”，这次勾选“始终允许”并允许
  chooseAdb();
  await until(async () => authDialog(), 10000);
  key('DPAD_DOWN', 'DPAD_CENTER'); // 焦点从“始终允许”往下落在“取消”
  await until(async () => (await toast()).startsWith('增强模式未连接'), 35000);
  await p.tap('#remoteRetry');
  ok(await until(async () => authDialog(), 10000), '网页点“重试”后电视上重新弹出授权框');
  key('DPAD_CENTER', 'DPAD_DOWN', 'DPAD_LEFT', 'DPAD_CENTER'); // 勾选“始终允许” → 按下落在“取消”，再往左到“允许”
}
ok(await until(async () => (await p.getAttribute('.ptop .mode', 'class')) === 'mode' && !(await toast()).startsWith('增强'), 35000),
  `增强模式已连接，网页不再提示：${await toast() || '无提示'}`);
tvShot('4-settings-connected');

// 5. 增强模式按键走 ADB，记录耗时
settingsApp();
lines = await presses(20);
ok(lines.every(l => l.includes('DOWN ADB 调试') && !l.includes('✗')), `增强模式按 20 次“下”都生效：${lines.at(-1)}`);
ok(p95(lines) <= 150, `增强模式（ADB）电视端处理耗时 P95 ${p95(lines)} ms（≤ 150 ms）`);
await p.tap('.rk[data-key=HOME]');
await sleep(500);
ok((await keyLog()).at(-1).includes('HOME') && !(await keyLog()).at(-1).includes('✗'), '主页键在增强模式下仍走无障碍');

// 6. 切回标准模式，留给其他测试
await api('/api/remote/standard', 'POST');
ok(await until(async () => (await mode()) === '标准', 3000), '测试结束切回标准模式');

await browser.close();
console.log(failed ? `\n${failed} 项失败` : '\n全部通过');
process.exit(failed ? 1 : 0);
