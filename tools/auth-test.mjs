// 设备授权测试。先 adb forward tcp:16688 tcp:6688，电视停在 BB Cast 主界面。
import { execSync } from 'node:child_process';
import http from 'node:http';

const BASE = 'http://localhost:16688';
const sleep = ms => new Promise(r => setTimeout(r, ms));
const log = (...a) => console.log(new Date().toISOString().slice(11, 19), ...a);
const sh = cmd => execSync(cmd, { env: process.env }).toString().trim();
const key = k => sh(`adb shell input keyevent ${k}`);
let failed = 0;
const ok = (cond, msg) => { if (!cond) failed++; log(cond ? '✓' : '✗', msg); };

// 0. 清空应用数据，保证已授权设备列表从空开始（第 5 步按位置找要移除的设备）
sh('adb shell pm clear com.bbcast.tv');
// 清空数据会把按应用设置的语言也清掉（模拟器实测），测试断言的是简体中文，重设一次
sh('adb shell cmd locale set-app-locales com.bbcast.tv --locales zh-CN');
// 清空后会先进首次引导（0.11.0 起）：先把四项权限都设好，引导每步焦点都在“继续”，按五次走完回到主界面
sh('adb shell pm grant com.bbcast.tv android.permission.ACCESS_FINE_LOCATION');
sh('adb shell appops set com.bbcast.tv REQUEST_INSTALL_PACKAGES allow');
sh('adb shell ime enable com.bbcast.tv/.BbIme');
sh('adb shell ime set com.bbcast.tv/.BbIme');
sh('adb shell settings put secure enabled_accessibility_services com.bbcast.tv/.BbAccessibilityService');
sh('adb shell am start -n com.bbcast.tv/.MainActivity');
await sleep(3000);
for (let i = 0; i < 5; i++) { key('DPAD_CENTER'); await sleep(1200); }
await sleep(2000);

// 1. 页面公开，接口要令牌，Host 必须是本机
ok((await fetch(`${BASE}/`)).status === 200, '页面 / 不需要令牌');
ok((await fetch(`${BASE}/api/state`)).status === 401, '不带令牌请求接口返回 401');
ok((await fetch(`${BASE}/api/state`, { headers: { 'X-BB-Token': 'abc' } })).status === 401, '错误令牌返回 401');
ok((await fetch(`${BASE}/api/key?ch=SYS&key=VOL_UP`, { method: 'POST' })).status === 401, '不带令牌发按键返回 401');
const hostStatus = await new Promise(r => http.get({ host: 'localhost', port: 16688, path: '/', headers: { Host: 'evil.example.com:6688' } }, res => r(res.statusCode)));
ok(hostStatus === 403, `Host 为外部域名时返回 403（实际 ${hostStatus}）`);
const originStatus = (await fetch(`${BASE}/api/pair`, { method: 'POST', headers: { Origin: 'https://evil.example.com' }, body: '{}' })).status;
ok(originStatus === 403, `Origin 为外部域名时 POST 返回 403（实际 ${originStatus}）`);

// 2. 扫码：从电视截图解出二维码里的网址，用配对码换令牌
sh('adb exec-out screencap -p > /tmp/bb-qr.png');
const jar = sh(`find ${process.env.HOME}/.gradle/caches/modules-2 -name core-3.5.4.jar | head -1`);
const qrUrl = sh(`java -cp ${jar} ${new URL('./QrDecode.java', import.meta.url).pathname} /tmp/bb-qr.png`);
const qrObj = new URL(qrUrl);
const pairKey = qrObj.searchParams.get('k') || qrObj.hash.replace('#k=', '');
log('二维码网址：', qrUrl.replace(pairKey, '<配对码>'));
const bad = await fetch(`${BASE}/api/pair`, { method: 'POST', body: JSON.stringify({ key: 'wrong' }) });
ok(bad.status === 403, '错误配对码返回 403');
const scan = await (await fetch(`${BASE}/api/pair`, { method: 'POST', body: JSON.stringify({ key: pairKey }), headers: { 'User-Agent': 'Mozilla/5.0 (iPhone; CPU iPhone OS 18_0 like Mac OS X) Safari/604.1' } })).json();
ok(!!scan.token, '扫码直接得到令牌（不用电视确认）');
const replay = await fetch(`${BASE}/api/pair`, { method: 'POST', body: JSON.stringify({ key: pairKey }) });
ok(replay.status === 403, '扫码成功后旧配对码自动轮换失效（重放返回 403）');
const who = await (await fetch(`${BASE}/api/whoami`, { headers: { 'X-BB-Token': scan.token } })).json();
ok(who.name === 'iPhone · Safari', `令牌可用，设备名 ${who.name}`);

// 3. 手动地址：弹窗期间若无障碍断开，请求立即结束不死锁、不封 IP；重开后电视弹窗默认焦点在“允许”，按 OK 即允许
// 网页的请求都带 X-BB-Lang，电视按它返回文字（i18n.js）；测试断言的是简体中文
const zh = { 'X-BB-Lang': 'zh-CN' };
const asMac = { 'User-Agent': 'Mozilla/5.0 (Macintosh; Intel Mac OS X 15_0) Chrome/130.0 Safari/537.36', ...zh };
let interrupted = fetch(`${BASE}/api/pair/request`, { method: 'POST', headers: asMac });
await sleep(1000);
sh('adb shell settings put secure enabled_accessibility_services null');
const intRes = await interrupted;
ok(intRes.status === 403 && (await intRes.json()).reason.includes('无障碍'), '弹窗期间无障碍断开时立即结束等待，不挂死');
sh('adb shell settings put secure enabled_accessibility_services com.bbcast.tv/.BbAccessibilityService');
await sleep(2000);
let req = fetch(`${BASE}/api/pair/request`, { method: 'POST', headers: asMac });
await sleep(1500);
sh('adb exec-out screencap -p > /tmp/bb-auth-prompt.png');
log('授权弹窗截图：/tmp/bb-auth-prompt.png');
// 同时第二个请求：电视正在处理时不再弹第二个
const busy = await (await fetch(`${BASE}/api/pair/request`, { method: 'POST', headers: zh })).json();
ok(busy.reason?.includes('另一台'), `同时第二个请求：${busy.reason}`);
key('DPAD_CENTER');
const allowed = await (await req).json();
ok(!!allowed.token, '电视上按 OK（默认焦点“允许”）后得到令牌');

// 4. 拒绝，并且 60 秒内不再弹窗
req = fetch(`${BASE}/api/pair/request`, { method: 'POST', headers: asMac });
await sleep(1500);
key('DPAD_DOWN'); await sleep(300); key('DPAD_CENTER');
const refused = await req;
ok(refused.status === 403 && (await refused.json()).reason === '未获授权', '选“拒绝”后返回“未获授权”');
const again = await (await fetch(`${BASE}/api/pair/request`, { method: 'POST', headers: zh })).json();
ok(again.reason?.includes('稍后'), `刚被拒绝后再请求：${again.reason}`);

// 5. 实时连接要令牌；设备被移除后连接立刻被断开（4401），令牌失效
const ws = new WebSocket(`ws://localhost:16688/ws?t=${allowed.token}`);
await new Promise(r => (ws.onopen = r));
ok(true, '带令牌的实时连接已建立');
const closed = new Promise(r => (ws.onclose = e => r(e.code)));
// 用遥控器操作：主界面“设置”→ 左侧下移两项到“已授权设备”（模拟器不是索尼，没有 IP 控制）→ 右键到第一台设备（扫码的 iPhone）的“移除”→ 下移到 Mac → 确定
sh('adb shell am start -n com.bbcast.tv/.MainActivity');
await sleep(2000);
key('DPAD_RIGHT'); await sleep(400); key('DPAD_CENTER'); await sleep(2500);
key('DPAD_DOWN'); await sleep(400); key('DPAD_DOWN'); await sleep(400); key('DPAD_CENTER'); await sleep(1000);
sh('adb exec-out screencap -p > /tmp/bb-settings.png');
log('设置页截图（移除前）：/tmp/bb-settings.png');
key('DPAD_RIGHT'); await sleep(400); key('DPAD_DOWN'); await sleep(400);
sh('adb exec-out screencap -p > /tmp/bb-settings-focus.png');
key('DPAD_CENTER');
const code = await Promise.race([closed, sleep(10000).then(() => 'timeout')]);
ok(code === 4401, `移除后实时连接被断开，关闭码 ${code}`);
ok((await fetch(`${BASE}/api/whoami`, { headers: { 'X-BB-Token': allowed.token } })).status === 401, '被移除设备的令牌返回 401');

// 6. 诊断和日志里不出现令牌、配对码
const diag = await (await fetch(`${BASE}/api/diag?t=${scan.token}`)).text();
ok(!diag.includes(scan.token) && !diag.includes(allowed.token) && !diag.includes(pairKey), '导出诊断里没有令牌和配对码');
// 诊断可以直接贴到公开 issue：有设备信息与升级开关状态，没有完整 IP 和设备名（含已被移除的设备名）
const parsedDiag = JSON.parse(diag);
ok(parsedDiag.device.model && parsedDiag.system.launcher, `导出诊断里有设备和系统信息：${parsedDiag.device.model}`);
ok(!!parsedDiag.app.updateState, `导出诊断里有在线升级状态：state=${parsedDiag.app.updateState}`);
ok(!/\b10\.0\.2\.15\b/.test(diag) && !diag.includes('iPhone · Safari') && !diag.includes('Mac · Chrome'), '导出诊断里 IP 只留前两段，当前与已移除设备名均已脱敏');
const sigOk = process.env.BB_RELEASE_SIG === '1'
  ? parsedDiag.signature === '0B:76:3D:FB:45:00:BE:1D'
  : /^[0-9A-F]{2}(:[0-9A-F]{2}){7}$/.test(parsedDiag.signature || '');
ok(sigOk, `导出诊断里有签名指纹：${parsedDiag.signature}`);
console.log(failed ? `${failed} 项失败` : '全部通过');
process.exit(failed ? 1 : 0);
