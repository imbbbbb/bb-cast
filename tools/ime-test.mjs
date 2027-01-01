// 输入测试：电视键盘 + 手机远程输入。输入框用电视“设置 → 设备名称 → 输入自定义名称”（Android TV 模拟器）。
// 先 adb forward tcp:16688 tcp:6688，BB Cast 为默认输入法、无障碍已开启。
// 用法：node tools/ime-test.mjs
import { execSync } from 'node:child_process';
import { mkdirSync } from 'node:fs';

// BROWSER=webkit 用 Safari 内核跑，默认 chromium
const pw = await import('playwright');
const { devices } = pw;
const engine = pw[process.env.BROWSER ?? 'chromium'];
const BASE = 'http://localhost:16688';
const OUT = '/tmp/bb-ime';
mkdirSync(OUT, { recursive: true });
const sleep = ms => new Promise(r => setTimeout(r, ms));
const sh = cmd => execSync(cmd, { env: process.env }).toString().trim();
const key = (...ks) => ks.forEach(k => sh(`adb shell input keyevent ${k}`));
const tvShot = name => sh(`adb exec-out screencap -p > ${OUT}/${name}.png`);
let failed = 0;
const ok = (cond, msg) => { if (!cond) failed++; console.log(cond ? '✓' : '✗', msg); };
async function until(fn, ms) {
  for (const end = Date.now() + ms; Date.now() < end; await sleep(200)) if (await fn()) return true;
  return false;
}
// 用遥控器在电视键盘上按键：每次都从左下角的“中/英”键出发（往下到底、往左到头），不依赖当前选中的位置
const ROWS = ['1234567890', "qwertyuiop", "asdfghjkl'", ' zxcvbnm']; // 第 3 行第 0 个是 shift
function fromCorner(...ks) { key(...Array(5).fill('DPAD_DOWN'), ...Array(10).fill('DPAD_LEFT'), ...ks); }
function tvType(word) {
  for (const c of word) {
    const r = ROWS.findIndex(row => row.includes(c));
    fromCorner(...Array(4 - r).fill('DPAD_UP'), ...Array(ROWS[r].indexOf(c)).fill('DPAD_RIGHT'), 'DPAD_CENTER');
  }
}
// 候选栏第 i 个：到数字行再往上进入候选栏，往左到第一个，再往右 i 个
function tvChoose(i) { fromCorner(...Array(5).fill('DPAD_UP'), ...Array(12).fill('DPAD_LEFT'), ...Array(i).fill('DPAD_RIGHT'), 'DPAD_CENTER'); }
const tvLang = () => fromCorner('DPAD_CENTER');
const tvSpace = () => fromCorner('DPAD_RIGHT', 'DPAD_RIGHT', 'DPAD_RIGHT', 'DPAD_CENTER');
const tvDelete = () => fromCorner('DPAD_UP', ...Array(8).fill('DPAD_RIGHT'), 'DPAD_CENTER');
const tvEnter = () => fromCorner('DPAD_RIGHT', 'DPAD_RIGHT', 'DPAD_RIGHT', 'DPAD_RIGHT', 'DPAD_CENTER');

// 打开系统输入框，弹出 BB Cast 键盘（选中“q”）
function openField() {
  sh('adb shell am force-stop com.android.tv.settings');
  sh('adb shell am start -a android.settings.DEVICE_NAME');
  execSync('sleep 2');
  key('DPAD_CENTER');
  execSync('sleep 1.5');
  // 名称列表的默认焦点在当前名称上，位置不固定；多按几次下，停在最后一项“输入自定义名称”
  key(...Array(8).fill('DPAD_DOWN'), 'DPAD_CENTER');
  execSync('sleep 2');
}

// 强行停止 BB Cast 后系统会把默认输入法换成别的（模拟器实测，push-test 第 8 步会这样做），先设回来
sh('adb shell ime set com.bbcast.tv/.BbIme');
sh('adb shell am start --activity-clear-top -n com.bbcast.tv/.MainActivity');
await sleep(1500);
sh(`adb exec-out screencap -p > ${OUT}/tv-qr.png`);
const jar = sh(`find ${process.env.HOME}/.gradle/caches/modules-2 -name core-3.5.4.jar | head -1`);
const qr = new URL(sh(`java -cp ${jar} ${new URL('./QrDecode.java', import.meta.url).pathname} ${OUT}/tv-qr.png`));

const browser = await engine.launch();
const p = await (await browser.newContext({ ...devices['iPhone 13'], locale: 'zh-CN' })).newPage();
await p.goto(`${BASE}/${qr.search || qr.hash}`);
await p.waitForSelector('#app:not([hidden])');
await p.waitForFunction(() => document.querySelector('.ptop .tvname').textContent !== '');
ok(await p.isVisible('#p-remote'), '没有输入框时停在“遥控”');
await p.tap('.pseg [data-page=input]');
ok((await p.textContent('#tvInput span')) === '电视上还没有打开输入框', `没有输入框时提示：${await p.textContent('#tvInput span')}`);
await p.tap('.pseg [data-page=remote]');

// 1. 电视上打开输入框：网页 1 秒内自动切到“输入”，显示“电视正在等待输入”和回车键文字
openField();
tvShot('1-keyboard');
ok(await until(() => p.isVisible('#p-input'), 1500), '电视上打开输入框后，网页自动切到“输入”');
ok((await p.textContent('#tvInput span')) === '电视正在等待输入', `状态：${await p.textContent('#tvInput span')} · ${await p.textContent('#tvInput small')}`);
const tvText = () => p.evaluate(() => document.querySelector('#tvText').hidden ? '' : document.querySelector('#tvText').textContent.replace('电视输入框里：', ''));

// 2. 打“我的”不发送，离开输入框再回来接着打，不能重复上屏
await p.fill('#text', '我的');
ok(await until(async () => (await tvText()) === '我的', 2000), `手机打字实时出现在电视输入框：${await tvText()}`);
key('BACK', 'BACK'); // 收起键盘、离开输入框
await sleep(1500);
ok((await p.inputValue('#text')) === '', '电视输入框结束后，手机框自动清空（未发送的字电视上已确认）');
openField();
await until(() => p.isVisible('#p-input'), 1500);
await p.fill('#text', '世界');
await sleep(800);
ok(await until(async () => (await tvText()) === '世界' || (await tvText()) === '我的世界', 2000), `再打开输入框接着打：电视上是“${await tvText()}”，不重复`);

// 3. 电视键盘打字：手机还有没发送的字时，先确认下来，手机框清空，两边不互相覆盖
const before = await tvText();
tvLang(); // 电视键盘默认中文，这几步测英文字母
tvType('q');
ok(await until(async () => (await tvText()) === before + 'q', 2000), `电视键盘按“q”：${before} → ${await tvText()}`);
ok((await p.inputValue('#text')) === '', '电视键盘打字后，手机框清空');
await p.fill('#text', 'ab');
await sleep(600);
await p.tap('#send');
ok(await until(async () => (await tvText()) === before + 'qab', 2000), `手机发送“ab”：${await tvText()}`);

// 4. 手机框空着时“退格”删电视上的字
await p.tap('#tBack');
ok(await until(async () => (await tvText()) === before + 'qa', 2000), `手机框空时退格删电视上的字：${await tvText()}`);

// 5. 长按退格清空：从“q”往下两行到 shift，再往右 8 个到退格
key('DPAD_DOWN', 'DPAD_DOWN', 'DPAD_RIGHT', 'DPAD_RIGHT', 'DPAD_RIGHT', 'DPAD_RIGHT', 'DPAD_RIGHT', 'DPAD_RIGHT', 'DPAD_RIGHT', 'DPAD_RIGHT');
tvShot('5-del');
sh('adb shell input keyevent --longpress DPAD_CENTER');
ok(await until(async () => (await tvText()) === '', 2000), `长按退格清空：“${await tvText()}”`);

// 5b. 手机“清空”清掉电视输入框里的全部文字：电视键盘打的“q”加手机打的“12”
key(...Array(4).fill('DPAD_UP'), 'DPAD_DOWN', ...Array(9).fill('DPAD_LEFT')); // 回到“q”
key('DPAD_CENTER');
await p.fill('#text', '12');
ok(await until(async () => (await tvText()) === 'q12', 2000), `电视键盘“q”+ 手机“12”：${await tvText()}`);
await p.tap('#tClear');
ok(await until(async () => (await tvText()) === '' && (await p.inputValue('#text')) === '', 2000), `手机“清空”后电视输入框全空：“${await tvText()}”`);

// 6. 最近发送：保留，最多 3 条，可以清空
ok((await p.textContent('#recent')).includes('ab'), '最近发送里有“ab”');
await p.tap('#clearRecent');
ok((await p.$$('#recent button')).length === 0 && await p.isHidden('#recentTitle'), '“清空”后最近发送没有了');

// 8. 拼音：电视键盘默认中文，拼音只显示在候选栏，选好才上屏
const clearTv = async () => { await p.tap('#tClear'); await until(async () => (await tvText()) === '', 2000); };
await clearTv();
tvLang(); // 第 3 步切成了英文，切回中文
tvType('jilupian');
await sleep(500);
tvShot('8-jilupian');
ok((await tvText()) === '', '打拼音时输入框里不出现字母（只在候选栏显示）');
tvChoose(0);
ok(await until(async () => (await tvText()) === '纪录片', 2000), `jilupian 第一个候选就是“纪录片”：${await tvText()}`);
await clearTv();
// 分两次选：先选“纪录”（第 4 个），剩下 pian 再选第一个（整句“纪录片”）
tvType('jilupian');
tvChoose(3);
await sleep(500);
tvShot('8-partial');
ok((await tvText()) === '', '只选了一部分时还不上屏');
tvChoose(0);
ok(await until(async () => (await tvText()) === '纪录片', 2000), `先选“纪录”再选“片”：${await tvText()}`);
await clearTv();
// 空格上屏第一个候选（常用词“少儿动画”）
tvType('shaoerdonghua');
tvSpace();
ok(await until(async () => (await tvText()) === '少儿动画', 2000), `shaoerdonghua + 空格：${await tvText()}`);
await clearTv();
// 退格删拼音字母、回车按字母上屏
tvType('nihao');
tvDelete();
tvEnter();
ok(await until(async () => (await tvText()) === 'niha', 2000), `nihao 退格一次再回车，按字母上屏：${await tvText()}`);
await clearTv();
// 中 / 英切换不丢正在输入的拼音；英文状态下字母直接上屏
tvType('ni');
tvLang();
ok(await until(async () => (await tvText()) === 'ni', 2000), `打了“ni”切到英文，拼音按字母上屏：${await tvText()}`);
tvType('a');
ok(await until(async () => (await tvText()) === 'nia', 2000), `英文状态字母直接上屏：${await tvText()}`);
tvShot('8-english');
tvLang(); // 切回中文，给后面的测试和下次使用
await clearTv();

// 7. 手机“回车”执行输入框动作（这里是“下一步”：确认名称，离开输入框）
await p.fill('#text', 'BB');
await sleep(500);
await p.tap('#tEnter');
ok(await until(async () => (await p.textContent('#tvInput span')) === '电视上还没有打开输入框', 3000), '手机“回车”执行了输入框的“下一步”，电视离开输入框');
await p.screenshot({ path: `${OUT}/phone-input.png` });
tvShot('7-after-enter');

await browser.close();
console.log(failed ? `${failed} 项失败` : '全部通过', `，截图在 ${OUT}/`);
process.exit(failed ? 1 : 0);
