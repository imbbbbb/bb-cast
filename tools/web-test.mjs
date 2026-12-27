// 访问端网页测试：用真实浏览器（Playwright Chromium）走手机版、电脑版的主要流程，截图存到 /tmp/bb-web/。
// 先 adb forward tcp:16688 tcp:6688，电视停在 BB Cast 主界面，BB Cast 为默认输入法。
// 用法：node tools/web-test.mjs
import { execSync } from 'node:child_process';
import { mkdirSync, writeFileSync } from 'node:fs';

// BROWSER=webkit 用 Safari 内核跑，默认 chromium
const pw = await import('playwright');
const { devices } = pw;
const engine = pw[process.env.BROWSER ?? 'chromium'];
const BASE = 'http://localhost:16688';
const OUT = '/tmp/bb-web';
mkdirSync(OUT, { recursive: true });
const sleep = ms => new Promise(r => setTimeout(r, ms));
const sh = cmd => execSync(cmd, { env: process.env }).toString().trim();
let failed = 0;
const ok = (cond, msg) => { if (!cond) failed++; console.log(cond ? '✓' : '✗', msg); };

// 扫码：从电视截图解出二维码网址，换成本机转发的地址
sh('adb shell am start --activity-clear-top -n com.bbcast.tv/.MainActivity');
await sleep(2000);
sh(`adb exec-out screencap -p > ${OUT}/tv-qr.png`);
const jar = sh(`find ${process.env.HOME}/.gradle/caches/modules-2 -name core-3.5.4.jar | head -1`);
const qr = new URL(sh(`java -cp ${jar} ${new URL('./QrDecode.java', import.meta.url).pathname} ${OUT}/tv-qr.png`));
const scanUrl = `${BASE}/${qr.hash}`;

const browser = await engine.launch();
// 电视端的遥控指令记录（/api/state 的 keys，每行“时间 按键 方式 耗时 …”），用来确认按键真的到了电视
let token;
const tvKeys = async () => (await (await fetch(`${BASE}/api/state`, { headers: { 'X-BB-Token': token } })).json()).keys.join('\n');

// ---------- 手机版 ----------
const phone = await browser.newContext({ ...devices['iPhone 13'], locale: 'zh-CN' });
const p = await phone.newPage();
await p.goto(scanUrl);
await p.waitForSelector('#app:not([hidden])');
token = await p.evaluate(() => localStorage.getItem('bbcast-token'));
ok(!!token, '手机扫码直接进入，得到令牌');
ok(p.url() === `${BASE}/`, '地址栏里的配对码已清掉');
await p.waitForFunction(() => document.querySelector('.ptop .tvname').textContent !== '');
ok(await p.isVisible('#p-remote'), '手机默认停在“遥控”');
ok(!(await p.isVisible('.side')), '手机不显示电脑版左侧栏');
ok((await p.textContent('.ptop .conn')) === '已连接', '顶部显示已连接');
ok(/BB Cast \d/.test(await p.textContent('.pfoot')), `底部显示版本号：${await p.textContent('.pfoot .ver')}`);
const scrollW = await p.evaluate(() => document.documentElement.scrollWidth <= innerWidth);
ok(scrollW, '手机竖屏没有横向滚动条');
await p.screenshot({ path: `${OUT}/phone-remote.png` });

// 遥控：方向键走标准模式
await p.tap('.pad [data-key=DOWN]');
await sleep(800);
ok(/ DOWN 标准 /.test(await tvKeys()), '点“下”，电视记录了 DOWN（标准模式）');
// 音量：页面上的数字跟着变
const v0 = await p.textContent('#volNum');
await p.tap('[data-key=VOL_UP]');
await p.waitForFunction(v => document.querySelector('#volNum').textContent !== v, v0, { timeout: 3000 }).catch(() => {});
ok((await p.textContent('#volNum')) !== v0, `音量 + 后页面数字 ${v0} → ${await p.textContent('#volNum')}`);
await p.tap('[data-key=VOL_DOWN]');

// 截屏：手机版遥控面板顶部常驻截屏，进来自动截一张；“查看大图 / 存储”打开大图
await p.waitForSelector('#bigshot img', { timeout: 5000 }).catch(() => {});
ok(!!(await p.$('#bigshot img')), '手机遥控面板顶部自动显示电视画面');
await p.screenshot({ path: `${OUT}/phone-remote.png` });
await p.tap('#viewShot');
ok(await p.isVisible('#sheetShot img') && (await p.getAttribute('#save', 'download') ?? '').endsWith('.jpg'), '“查看大图 / 存储”打开大图，可以存储');
await p.screenshot({ path: `${OUT}/phone-shot.png` });
await p.tap('#mask', { position: { x: 20, y: 20 } });

// 打字键切到输入；输入面板（电视停在 BB Cast 主界面，没有输入框）
await p.tap('#toInput');
ok(await p.isVisible('#p-input'), '“打字”键切到输入面板，页面没有刷新');
await p.fill('#text', 'bbcast');
await sleep(800);
const hint = await p.textContent('#tvInput span');
ok(hint === '电视上还没有打开输入框', `电视上没有输入框时提示原因：${hint}`);
await p.tap('#send');
await sleep(800);
ok((await p.inputValue('#text')) === '', '“发送”后手机输入框清空');
ok((await p.textContent('#recent')).includes('bbcast'), '最近发送里有刚发的文字');
await p.screenshot({ path: `${OUT}/phone-input.png` });

// 上传：手机端不设 accept 防止 Android WebView 白名单与 iOS 自定义 UTI 将 .apk 置灰，静态资源带 no-cache；显示电视架构提示；非 APK 直接拒绝
await p.tap('.pseg [data-page=upload]');
ok((await p.getAttribute('#file', 'accept')) === null, '手机版文件选择不设 accept 过滤');
ok((await fetch(`${BASE}/web/app.js`)).headers.get('cache-control') === 'no-cache', '网页静态资源返回 Cache-Control: no-cache');
ok(await p.isVisible('#tvArch') && /64 位|32 位|架构/.test(await p.textContent('#tvArch')), `上传页显示电视架构提示：${await p.textContent('#tvArch')}`);
writeFileSync(`${OUT}/note.txt`, 'hello');
await p.setInputFiles('#file', [`${OUT}/note.txt`]);
ok((await p.textContent('.row small')).includes('note.txt 不是 APK'), '非 APK 文件被拒绝并提示文件名');
await p.screenshot({ path: `${OUT}/phone-upload.png` });

// ---------- 电脑版（同一令牌） ----------
const desk = await browser.newContext({ viewport: { width: 1280, height: 800 }, locale: 'zh-CN' });
await desk.addInitScript(t => localStorage.setItem('bbcast-token', t), token);
const d = await desk.newPage();
await d.goto(`${BASE}/`);
await d.waitForSelector('#app:not([hidden])');
await d.waitForFunction(() => document.querySelector('.side .tvname').textContent !== '');
ok(await d.isVisible('.side') && await d.isVisible('#p-upload'), '电脑版：左侧栏，默认停在“上传”');
ok((await d.getAttribute('#file', 'accept')) === '.apk,application/vnd.android.package-archive', '纯电脑版文件选择保留精准 .apk 过滤');
await d.screenshot({ path: `${OUT}/desk-upload.png` });

// 整窗拖入文件
const dt = await d.evaluateHandle(() => {
  const t = new DataTransfer();
  t.items.add(new File([new Uint8Array(1024)], 'drag.txt'));
  return t;
});
await d.dispatchEvent('main', 'dragenter', { dataTransfer: dt });
ok(await d.isVisible('#dropmask'), '拖入文件时整窗显示“松开即可上传”');
await d.dispatchEvent('main', 'drop', { dataTransfer: dt });
await d.waitForSelector('.row', { timeout: 3000 });
ok((await d.textContent('.row b')) === 'drag.txt', '拖到窗口任意位置即交给上传（这里用非 APK，不弹电视确认）');

await d.click('.side [data-page=input]');
await d.screenshot({ path: `${OUT}/desk-input.png` });
await d.click('.side [data-page=remote]');
await d.waitForSelector('#bigshot img', { timeout: 5000 }).catch(() => {});
ok(!!(await d.$('#bigshot img')), '电脑版遥控页自动显示截屏大图');
await d.screenshot({ path: `${OUT}/desk-remote.png` });
for (const k of ['ArrowUp', 'Enter', 'Escape', ' ']) await d.keyboard.press(k);
await sleep(1500);
const log3 = await tvKeys();
ok(/ UP [\s\S]* OK [\s\S]* BACK [\s\S]* OK /.test(log3), '键盘 ↑ 回车 esc 空格 依次变成 UP OK BACK OK');
// 光标在输入框里时不触发遥控
await d.click('.side [data-page=input]');
await d.click('#text');
await d.keyboard.press('ArrowLeft');
await d.click('.side [data-page=remote]');
await sleep(800);
ok(!/LEFT/.test((await tvKeys()).slice(log3.length)), '光标在输入框里时方向键不发给电视');

// 窗口拖窄到 900 以下，不刷新就切到手机版
await d.setViewportSize({ width: 820, height: 800 });
await sleep(300);
ok(!(await d.isVisible('.side')) && await d.isVisible('.pseg'), '窗口宽度小于 900 px 时自动切到手机版');
ok((await d.getAttribute('#file', 'accept')) === null, '切到窄屏手机版时同步移除文件选择 accept');
await d.screenshot({ path: `${OUT}/desk-narrow.png` });

// ---------- 手动输入地址：等待电视确认 ----------
const fresh = await browser.newContext({ ...devices['Pixel 7'], locale: 'zh-CN' });
const f = await fresh.newPage();
await f.goto(`${BASE}/`);
await f.waitForSelector('.gate.waiting', { timeout: 5000 });
await sleep(1500);
ok(/\d+ 秒/.test(await f.textContent('#gateCount')), `等待页显示倒计时：${await f.textContent('#gateCount')}`);
await f.screenshot({ path: `${OUT}/gate-waiting.png` });
sh(`adb exec-out screencap -p > ${OUT}/tv-auth.png`);
sh('adb shell input keyevent DPAD_DOWN');
await sleep(300);
sh('adb shell input keyevent DPAD_CENTER');
await f.waitForSelector('.gate.refused', { timeout: 5000 });
ok((await f.textContent('#gateTitle')) === '未获授权', `电视上拒绝后显示：未获授权 · ${await f.textContent('#gateText')}`);
await f.screenshot({ path: `${OUT}/gate-refused.png` });

await browser.close();
console.log(failed ? `${failed} 项失败` : '全部通过', `，截图在 ${OUT}/`);
process.exit(failed ? 1 : 0);
