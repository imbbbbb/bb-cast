// 多设备发现测试：用“假电视”（tools/make-fake-tv.sh 生成，装在同一台模拟器上）冒充局域网里的另一台 BB Cast 电视。
// 先 adb forward tcp:16688 tcp:6688，装好 /tmp/bb-fake/fake-tv.apk。
// 用法：node tools/peers-test.mjs
import { execSync } from 'node:child_process';
import { mkdirSync } from 'node:fs';

const { chromium, devices } = await import('playwright');
const BASE = 'http://localhost:16688';
const OUT = '/tmp/bb-peers';
mkdirSync(OUT, { recursive: true });
const sleep = ms => new Promise(r => setTimeout(r, ms));
const sh = cmd => execSync(cmd, { env: process.env }).toString().trim();
let failed = 0;
const ok = (cond, msg) => { if (!cond) failed++; console.log(cond ? '✓' : '✗', msg); };
async function until(fn, ms) {
  for (const end = Date.now() + ms; Date.now() < end; await sleep(200)) if (await fn()) return true;
  return false;
}
// 假电视已经在运行时 am start 只会把它调到前台，不会用新名字再注册，所以先停掉
const fakeTv = name => {
  sh('adb shell am force-stop com.bbcast.faketv');
  // 整条命令再包一层双引号：adb shell 会把参数交给电视上的 sh 再解析一遍
  sh(`adb shell "am start -n com.bbcast.faketv/.Main --es name '${name}'"`);
  execSync('sleep 1');
  sh('adb shell am start --activity-clear-top -n com.bbcast.tv/.MainActivity');
};

sh('adb shell am force-stop com.bbcast.faketv');
sh('adb shell am start --activity-clear-top -n com.bbcast.tv/.MainActivity');
await sleep(3000);
sh(`adb exec-out screencap -p > ${OUT}/tv-qr.png`);
const jar = sh(`find ${process.env.HOME}/.gradle/caches/modules-2 -name core-3.5.4.jar | head -1`);
const qr = new URL(sh(`java -cp ${jar} ${new URL('./QrDecode.java', import.meta.url).pathname} ${OUT}/tv-qr.png`));

const browser = await chromium.launch();
const p = await (await browser.newContext({ ...devices['iPhone 13'], locale: 'zh-CN' })).newPage();
await p.goto(`${BASE}/${qr.hash}`);
await p.waitForSelector('#app:not([hidden])');
await p.waitForFunction(() => document.querySelector('.ptop .tvname').textContent !== '');
const token = await p.evaluate(() => localStorage.getItem('bbcast-token'));
const tvName = await p.textContent('.ptop .tvname');
// 电脑用同一个令牌（页面加载前写进 localStorage），省掉一次电视上的授权
const desk = await browser.newContext({ viewport: { width: 1280, height: 800 }, locale: 'zh-CN' });
await desk.addInitScript(t => localStorage.setItem('bbcast-token', t), token);
const d = await desk.newPage();
await d.goto(`${BASE}/#p=remote`);
await d.waitForSelector('#app:not([hidden])');
await d.waitForFunction(() => document.querySelector('.side .tvname').textContent !== '');
const sideNames = () => d.$$eval('#sidePeers a span', s => s.map(e => e.textContent));

// 1. 地址带 #p=remote：从别的电视切过来时停在原来那一页
ok(await d.isVisible('#p-remote'), '地址带 #p=remote 时电脑版停在“遥控”');
// 手机和电脑几乎同时进遥控页各截一张：系统限制约 1 秒一张，电视端排开后两边都应该拿到
ok(!!(await d.waitForSelector('#bigshot img', { timeout: 6000 }).catch(() => null)), `手机和电脑同时进遥控页，电脑也拿到截屏：${await d.textContent('#bigshot')}`);

// 2. 只有自己时：不列出自己，手机电视名后面没有 ⌄
ok((await sideNames()).length === 0, `只有这一台电视时侧栏只有它自己：${await sideNames()}`);
ok(!(await p.getAttribute('#tvPick', 'class')).includes('multi'), '手机电视名不能点');

// 3. 局域网里出现另一台：10 秒内出现在列表里
let t0 = Date.now();
fakeTv('卧室电视');
ok(await until(async () => (await sideNames()).includes('卧室电视'), 10000), `另一台电视 ${((Date.now() - t0) / 1000).toFixed(1)} 秒后出现在电脑版侧栏`);
ok(!(await sideNames()).includes(tvName), `列表里不重复列出自己（${tvName}）`);
const href = await d.evaluate(() => { const a = document.querySelector('#sidePeers a'); a.onclick(); return a.href; });
ok(href === 'http://10.0.2.15:6689/#p=remote', `点它跳到那台电视的地址并停在同一页：${href}`);
await d.screenshot({ path: `${OUT}/desk.png` });

// 4. 手机版：电视名后面出现 ⌄，点开是电视列表
ok(await until(async () => (await p.getAttribute('#tvPick', 'class')).includes('multi'), 3000), '手机电视名后面出现 ⌄');
await p.tap('#tvPick');
ok(await p.isVisible('#tvMenu'), '点电视名展开列表');
ok((await p.$$eval('#tvMenuPeers a span', s => s.map(e => e.textContent))).includes('卧室电视'), '手机列表里有“卧室电视”');
await p.screenshot({ path: `${OUT}/phone-menu.png` });

// 5. 电视名来自局域网里的其他设备，不能当 HTML 执行
fakeTv('<img src=x onerror=alert(1)>');
ok(await until(async () => (await sideNames()).includes('<img src=x onerror=alert(1)>'), 10000), '名字里的 HTML 按原文显示');
ok(!(await d.$('#sidePeers img')), '没有生成 img 元素');

// 6. 那台电视关掉后从列表消失
t0 = Date.now();
sh('adb shell am force-stop com.bbcast.faketv');
ok(await until(async () => (await sideNames()).length === 0, 15000), `另一台电视关掉 ${((Date.now() - t0) / 1000).toFixed(1)} 秒后从列表消失`);
ok(await until(async () => !(await p.getAttribute('#tvPick', 'class')).includes('multi') && !(await p.isVisible('#tvMenu')), 3000), '手机列表收起，电视名不能点');

// 7. 电视改名后重新广播
const log = async () => (await (await fetch(`${BASE}/api/state`, { headers: { 'X-BB-Token': token } })).json()).log.join('\n');
sh(`adb shell settings put global device_name 阶段七测试`);
ok(await until(async () => (await log()).includes('[局域网广播] 已注册 阶段七测试'), 6000), '改电视名后 6 秒内用新名字重新注册');
sh(`adb shell settings put global device_name '${tvName}'`);
await until(async () => (await log()).includes(`[局域网广播] 已注册 ${tvName}`), 6000);

await browser.close();
console.log(failed ? `\n${failed} 项失败` : '\n全部通过');
process.exit(failed ? 1 : 0);
