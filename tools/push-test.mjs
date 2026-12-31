// 推送测试：用真实浏览器（Playwright Chromium，手机版页面）走推送的各种情况，电视上的弹窗和系统安装确认用 adb 按键操作。
// 先 adb forward tcp:16688 tcp:6688，电视停在 BB Cast 主界面，无障碍已开启；先用 tools/make-test-apks.sh /tmp/bb-apks 生成测试 APK。
// 用法：node tools/push-test.mjs <BB Cast 的 APK（测自我升级）>
import { execSync } from 'node:child_process';
import { copyFileSync, mkdirSync, readFileSync, writeFileSync } from 'node:fs';

// BROWSER=webkit 用 Safari 内核跑，默认 chromium
const pw = await import('playwright');
const { devices } = pw;
const engine = pw[process.env.BROWSER ?? 'chromium'];
const BASE = 'http://localhost:16688';
const APKS = '/tmp/bb-apks';
const OUT = '/tmp/bb-push';
const SELF = process.argv[2];
mkdirSync(OUT, { recursive: true });
const sleep = ms => new Promise(r => setTimeout(r, ms));
const sh = cmd => execSync(cmd, { env: process.env }).toString().trim();
const key = (...ks) => ks.forEach(k => sh(`adb shell input keyevent ${k}`));
const tvShot = name => sh(`adb exec-out screencap -p > ${OUT}/${name}.png`);
const top = () => sh('adb shell dumpsys activity activities | grep -m1 topResumedActivity || true');
let failed = 0;
const ok = (cond, msg) => { if (!cond) failed++; console.log(cond ? '✓' : '✗', msg); };

async function until(fn, ms, what) {
  for (const end = Date.now() + ms; Date.now() < end; await sleep(300)) if (await fn()) return true;
  console.log('  等待超时：', what);
  return false;
}
// 系统安装确认页：默认焦点在“取消”，往左是“安装”
async function installDialog(choice) {
  if (!await until(() => top().includes('packageinstaller'), 10000, '系统安装确认页')) return;
  await sleep(800);
  if (choice === 'install') key('DPAD_LEFT');
  key('DPAD_CENTER');
}

for (const pkg of ['com.bbcast.testapp', 'com.bbcast.testlib']) try { sh(`adb uninstall ${pkg}`); } catch {}
sh('adb shell am start --activity-clear-top -n com.bbcast.tv/.MainActivity');
await sleep(1500);
sh(`adb exec-out screencap -p > ${OUT}/tv-qr.png`);
const jar = sh(`find ${process.env.HOME}/.gradle/caches/modules-2 -name core-3.5.4.jar | head -1`);
const qr = new URL(sh(`java -cp ${jar} ${new URL('./QrDecode.java', import.meta.url).pathname} ${OUT}/tv-qr.png`));

const browser = await engine.launch();
const ctx = await browser.newContext({ ...devices['iPhone 13'], locale: 'zh-CN' });
const p = await ctx.newPage();
await p.goto(`${BASE}/${qr.search || qr.hash}`);
await p.waitForSelector('#app:not([hidden])');
const token = await p.evaluate(() => localStorage.getItem('bbcast-token'));
await p.tap('.pseg [data-page=upload]');
const row = name => p.$$eval('.row', (rs, n) => rs.filter(r => r.querySelector('b').textContent === n).map(r => ({
  small: r.querySelector('small').textContent, buttons: [...r.querySelectorAll('button')].map(b => b.textContent + (b.disabled ? '(置灰)' : '')),
}))[0], name);
const rowIs = (name, re) => until(async () => re.test((await row(name))?.small ?? ''), 30000, `${name} ${re}`);
const tvLog = async () => (await (await fetch(`${BASE}/api/state`, { headers: { 'X-BB-Token': token } })).json()).log.join('\n');

// 1. 单个文件：电视确认 → 上传 → 系统安装 → 已安装 → 打开（4.3、4.7、4.9a）
await p.setInputFiles('#file', `${APKS}/launcher-v2.apk`);
ok(await rowIs('launcher-v2.apk', /等待电视确认/), '选择文件后先显示“等待电视确认”');
await sleep(800);
tvShot('1-confirm');
key('DPAD_CENTER'); // 默认焦点“接收并安装”
await installDialog('install');
ok(await rowIs('launcher-v2.apk', /KB · \d\d:\d\d/), `安装成功，记录变成“已安装”：${(await row('launcher-v2.apk')).small}`);
ok((await row('launcher-v2.apk')).buttons.includes('打开'), '已安装的记录有“打开”按钮');
await p.click('.row:has(b:text-is("launcher-v2.apk")) button');
ok(await until(() => top().includes('com.bbcast.testapp'), 3000, '打开应用'), '点“打开”后 3 秒内电视打开该应用');
key('BACK');
sh('adb shell am start --activity-clear-top -n com.bbcast.tv/.MainActivity');
await sleep(1500);

// 1b. 接收后在系统安装确认页按主页键离开：记录上出现“安装”，点了重新弹出确认页
await p.setInputFiles('#file', `${APKS}/nolauncher.apk`);
await rowIs('nolauncher.apk', /等待电视确认/);
await sleep(800);
key('DPAD_CENTER');
await until(() => top().includes('packageinstaller'), 10000, '系统安装确认页');
await sleep(800);
key('HOME');
ok(await until(async () => (await row('nolauncher.apk'))?.buttons.includes('安装'), 5000, '安装按钮'), `离开安装确认页后记录有“安装”按钮：${JSON.stringify(await row('nolauncher.apk'))}`);
await p.click('.row:has(b:text-is("nolauncher.apk")) button:text-is("安装")');
await installDialog('install');
ok(await rowIs('nolauncher.apk', /没有桌面入口/), `点“安装”重新弹出确认页并装好：${(await row('nolauncher.apk')).small}`);
sh('adb uninstall com.bbcast.testlib');
sh('adb shell am start --activity-clear-top -n com.bbcast.tv/.MainActivity');
await sleep(1500);

// 2. 电视上拒绝（4.3）
await p.setInputFiles('#file', `${APKS}/launcher-v1.apk`);
await rowIs('launcher-v1.apk', /等待电视确认/);
await sleep(800);
key('DPAD_DOWN', 'DPAD_CENTER');
ok(await rowIs('launcher-v1.apk', /电视已拒绝/), '电视上选“拒绝”后显示“电视已拒绝”');

// 3. 一次两个文件：一个确认弹窗；版本更旧、签名冲突各自显示原因（4.8）
await p.setInputFiles('#file', [`${APKS}/launcher-v1.apk`, `${APKS}/launcher-other.apk`]);
await rowIs('launcher-other.apk', /等待电视确认/);
await sleep(800);
tvShot('3-batch');
key('DPAD_CENTER');
// 传完后一个停在“等待安装确认”、另一个“排队安装”（同一时间只提交一个安装会话），由下面一行处理；这里只等两个都传完
await until(async () => !/等待电视确认|排队中|上传中|传输中/.test((await row('launcher-other.apk')).small), 20000, '两个文件传完');
// 版本更旧、签名冲突在提交时就失败，或者先弹系统确认；弹了就点安装
for (let i = 0; i < 2 && /等待安装确认/.test((await row('launcher-v1.apk')).small + (await row('launcher-other.apk')).small); i++) await installDialog('install');
ok(await rowIs('launcher-v1.apk', /版本比已安装的旧/), `较旧版本：${(await row('launcher-v1.apk')).small}`);
ok(await rowIs('launcher-other.apk', /签名冲突/), `签名不同：${(await row('launcher-other.apk')).small}`);

// 4. 系统安装确认页点“取消”（4.8）
await p.setInputFiles('#file', `${APKS}/nolauncher.apk`);
await rowIs('nolauncher.apk', /等待电视确认/);
await sleep(800);
key('DPAD_CENTER');
await installDialog('cancel');
ok(await rowIs('nolauncher.apk', /已取消安装/), `安装确认页取消：${(await row('nolauncher.apk')).small}`);

// 5. 没有桌面入口：“打开”置灰（4.9a）
await p.setInputFiles('#file', `${APKS}/nolauncher.apk`);
await rowIs('nolauncher.apk', /等待电视确认/);
await sleep(800);
key('DPAD_CENTER');
await installDialog('install');
await rowIs('nolauncher.apk', /没有桌面入口|KB ·/);
ok((await row('nolauncher.apk')).buttons.includes('打开(置灰)'), `没有桌面入口：${JSON.stringify(await row('nolauncher.apk'))}`);

// 6. 卸载后“打开”消失（4.9a），以及微信自动重命名的 .apk.1 直接推送还原文件名并安装
sh('adb uninstall com.bbcast.testapp');
ok(await rowIs('launcher-v2.apk', /已卸载/) && !(await row('launcher-v2.apk')).buttons.length, '应用被卸载后显示“已卸载”，没有“打开”按钮');
copyFileSync(`${APKS}/launcher-v2.apk`, `${OUT}/wechat-send.apk.1`);
await p.setInputFiles('#file', `${OUT}/wechat-send.apk.1`);
ok(await rowIs('wechat-send.apk', /等待电视确认/), '微信 .apk.1 文件自动还原为 .apk 请求电视确认');
await sleep(800);
key('DPAD_CENTER');
await installDialog('install');
ok(await rowIs('wechat-send.apk', /KB · \d\d:\d\d/), `微信 .apk.1 安装成功：${(await row('wechat-send.apk')).small}`);
sh('adb uninstall com.bbcast.testapp');
await p.screenshot({ path: `${OUT}/phone-records.png`, fullPage: true });
tvShot('6-home');

// 7. 大文件：限速上传，中途看内存；传完因为不是真 APK 而失败；再传一个中途取消（4.4、4.5、4.8、4.10）
writeFileSync(`${OUT}/big.apk`, Buffer.alloc(200 * 1048576, 7));
const cdp = await ctx.newCDPSession(p);
await cdp.send('Network.emulateNetworkConditions', { offline: false, latency: 0, downloadThroughput: -1, uploadThroughput: 40 * 1048576 });
const pss = () => Number(sh('adb shell dumpsys meminfo com.bbcast.tv | grep -m1 "TOTAL PSS"').match(/TOTAL PSS:\s+(\d+)/)[1]);
const before = pss();
await p.setInputFiles('#file', `${OUT}/big.apk`);
await rowIs('big.apk', /等待电视确认/);
await sleep(800);
key('DPAD_CENTER');
await rowIs('big.apk', /上传中 [1-9]\d%/);
const during = pss();
ok(during - before < 50 * 1024, `上传 200 MB 期间内存：${before >> 10} MB → ${during >> 10} MB（流式写盘）`);
const pctSeen = (await row('big.apk')).small;
ok(await rowIs('big.apk', /不是有效的安装包/), `传完后：${(await row('big.apk')).small}（中途进度 ${pctSeen}）`);
await p.setInputFiles('#file', `${OUT}/big.apk`);
await until(async () => (await p.$$('.row b')).length && /等待电视确认/.test((await p.$$eval('.row small', s => s.map(x => x.textContent))).join()), 10000, '第二次确认');
await sleep(800);
key('DPAD_CENTER');
await until(async () => /上传中 [1-9]/.test((await p.$$eval('.row small', s => s[0].textContent))), 10000, '第二次开始上传');
await p.click('.row:first-child button:text-is("取消")');
ok(await until(async () => /已取消/.test(await p.$eval('.row:first-child small', s => s.textContent)), 5000, '取消'), '上传中途可以取消，记录显示“已取消”');
await cdp.send('Network.emulateNetworkConditions', { offline: false, latency: 0, downloadThroughput: -1, uploadThroughput: -1 });

// 8. 重启 BB Cast 后记录还在（4.9）
const count = (await p.$$('.row')).length;
sh('adb shell am force-stop com.bbcast.tv');
sh('adb shell settings put secure enabled_accessibility_services com.bbcast.tv/.BbAccessibilityService');
sh('adb shell am start --activity-clear-top -n com.bbcast.tv/.MainActivity');
await until(async () => (await p.textContent('.ptop .conn')) === '已连接', 20000, '重连');
await sleep(1500);
ok((await p.$$('.row')).length === count, `强行停止再打开后记录还在（${count} 条），网页自动重连`);

// 8b. 架构不兼容拦截：前端秒级解析 ZIP 中央目录直接拦截（不发请求、不弹电视确认），电视端收包后亦有兜底校验
let pushRequests = 0;
const countReq = req => { if (req.url().includes('/api/push')) pushRequests++; };
p.on('request', countReq);
await p.setInputFiles('#file', [`${APKS}/only-32bit.apk`, `${APKS}/only-x86.apk`]);
ok(await rowIs('only-32bit.apk', /仅支持 32 位|架构不兼容/), `前端直接拦截不兼容位数包：${(await row('only-32bit.apk'))?.small}`);
ok(await rowIs('only-x86.apk', /架构不兼容.*x86_64/), `前端直接拦截 x86 包：${(await row('only-x86.apk'))?.small}`);
ok(pushRequests === 0, '前端秒级拦截不兼容 APK 时零网络上传、不打扰电视');
p.off('request', countReq);

const x86Bytes = readFileSync(`${APKS}/only-x86.apk`);
const ask = fetch(`${BASE}/api/push`, {
  method: 'POST',
  headers: { 'X-BB-Token': token, 'X-BB-Lang': 'zh-CN' },
  body: JSON.stringify({ files: [{ name: 'backend-x86.apk', size: x86Bytes.length }] }),
});
await sleep(1000);
key('DPAD_CENTER');
const { ids: [x86Id] } = await (await ask).json();
await fetch(`${BASE}/api/push/${x86Id}`, { method: 'POST', headers: { 'X-BB-Token': token }, body: x86Bytes });
ok(await rowIs('backend-x86.apk', /架构不兼容（仅支持 x86_64）/), `绕过前端直传时电视端兜底拦截：${(await row('backend-x86.apk'))?.small}`);

// 9. 无障碍关闭时：BB Cast 在前台仍可回退界面内弹窗确认；退到后台后不接收并提示暂停（2.8a）
sh('adb shell settings put secure enabled_accessibility_services null');
await sleep(2500);
await p.setInputFiles('#file', `${APKS}/launcher-v2.apk`);
ok(await until(async () => /等待电视确认/.test(await p.$eval('.row:first-child small', s => s.textContent)), 5000, '前台弹窗确认'), '无障碍关闭但 BB Cast 在前台时仍可弹出接收确认');
await sleep(800);
tvShot('9a-fg-prompt');
key('DPAD_DOWN', 'DPAD_CENTER');
ok(await until(async () => /电视已拒绝/.test(await p.$eval('.row:first-child small', s => s.textContent)), 5000, '前台弹窗拒绝'), '无障碍关闭时前台确认弹窗可正常操作');
key('HOME');
await sleep(1500);
await p.setInputFiles('#file', `${APKS}/launcher-v2.apk`);
ok(await until(async () => /推送已暂停/.test(await p.textContent('#pushHint')), 5000, '暂停提示'), `无障碍关闭且退到后台时：${await p.textContent('#pushHint')}`);
sh('adb shell settings put secure enabled_accessibility_services com.bbcast.tv/.BbAccessibilityService');
sh('adb shell am start --activity-clear-top -n com.bbcast.tv/.MainActivity');
await sleep(2500);

// 10. 用推送升级 BB Cast 自己（8.2）
if (SELF) {
  await p.setInputFiles('#file', SELF);
  await until(async () => /等待电视确认/.test(await p.$eval('.row:first-child small', s => s.textContent)), 10000, '自我升级确认');
  await sleep(800);
  key('DPAD_CENTER');
  await installDialog('install');
  const t0 = Date.now();
  await sleep(3000);
  ok(await until(async () => (await p.textContent('.ptop .conn')) === '已连接', 30000, '升级后重连'), `升级后网页自动重连（${((Date.now() - t0) / 1000 + 3).toFixed(0)} 秒内）`);
  // 带 Google 服务的设备上，Play 保护机制目前把 BB Cast 判为有害应用并拒绝安装（2026-11-24 起，模拟器实测）。
  // 这时记录要写明原因，而不是“已取消安装”；BB Cast 被拦时不重连（进程没被替换），上面那条“重连”照样成立
  await until(async () => /\d\d:\d\d$|Play/.test(await p.$eval('.row:first-child small', s => s.textContent)), 10000, '升级记录');
  const record = await p.$eval('.row:first-child small', s => s.textContent);
  if (record.includes('Play')) console.log('  （这台设备的 Google Play 保护机制拦截了 BB Cast，没能测到真正的自我升级）');
  ok(/\d\d:\d\d$/.test(record) || record.includes('被 Google Play 保护机制拦截'), `升级记录：${record}`);
  sh('adb shell settings put secure enabled_accessibility_services com.bbcast.tv/.BbAccessibilityService');
}

await browser.close();
console.log(failed ? `${failed} 项失败` : '全部通过', `，截图在 ${OUT}/`);
process.exit(failed ? 1 : 0);
