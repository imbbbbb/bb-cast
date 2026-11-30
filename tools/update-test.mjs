// 在线升级测试：本机起一个 HTTP 服务器冒充 GitHub Releases（模拟器通过 10.0.2.2 访问），按用例换 latest.json。
// 前提：电视上装的 BB Cast 是用 -Pbbcast.updateUrl=http://10.0.2.2:8765/latest.json 构建的旧版本，已走过引导，BB Cast 是默认输入法；
// 先 adb forward tcp:16688 tcp:6688；先用 tools/make-test-apks.sh /tmp/bb-apks 生成测试 APK。
// 用法：node tools/update-test.mjs <已安装的旧版 APK> <新版 APK（同一把密钥、版本号更高）> <新版 APK（另一把密钥签名）>
import { execSync } from 'node:child_process';
import { createHash } from 'node:crypto';
import { readFileSync, statSync } from 'node:fs';
import http from 'node:http';

const [OLD, NEW, OTHER_KEY] = process.argv.slice(2);
const PKG = 'com.bbcast.tv';
const sleep = ms => new Promise(r => setTimeout(r, ms));
const sh = cmd => execSync(cmd, { env: process.env }).toString().trim();
let failed = 0;
const ok = (cond, msg) => { if (!cond) failed++; console.log(cond ? '✓' : '✗', msg); };
async function until(fn, ms) {
  for (const end = Date.now() + ms; Date.now() < end; await sleep(500)) if (await fn()) return true;
  return false;
}

// ---------- 冒充 GitHub Releases ----------
const files = { 'old.apk': OLD, 'new.apk': NEW, 'other-key.apk': OTHER_KEY, 'other-package.apk': '/tmp/bb-apks/launcher-v2.apk' };
let latest = null; // null 时 latest.json 返回 500（服务器出错 / 连不上）
const requests = [];
http.createServer((req, res) => {
  requests.push(req.url);
  if (req.url === '/latest.json' && latest) return res.end(JSON.stringify(latest));
  const name = req.url.replace('/files/', '');
  if (files[name]) return res.end(readFileSync(files[name]));
  res.statusCode = 500;
  res.end('error');
}).listen(8765);
const info = f => ({ size: statSync(f).size, sha256: createHash('sha256').update(readFileSync(f)).digest('hex') });
const versionCode = f => Number(sh(`$ANDROID_HOME/build-tools/36.0.0/aapt2 dump badging ${f} | grep -o "versionCode='[0-9]*'" | grep -o "[0-9]*"`));
const versionName = f => sh(`$ANDROID_HOME/build-tools/36.0.0/aapt2 dump badging ${f} | grep -o "versionName='[^']*'" | cut -d"'" -f2`);
// latest.json：版本号写新版的，文件、大小、哈希可以分别指定，用来造各种不一致
const publish = (file, over = {}) => {
  latest = { versionCode: versionCode(NEW), versionName: versionName(NEW), url: `http://10.0.2.2:8765/files/${file}`, ...info(files[file]), notes: { 'zh-CN': '测试更新说明', en: 'Test notes' }, ...over };
};

// ---------- 电视上的操作 ----------
// uiautomator 偶尔被系统结束（退出码 137）或读不到空闲状态：这一次算没读到，until 会再读
const texts = () => {
  try {
    sh('adb shell uiautomator dump /sdcard/bb-upd.xml >/dev/null');
    return sh('adb shell cat /sdcard/bb-upd.xml');
  } catch {
    return '';
  }
};
const screenHas = s => texts().includes(s);
// 点界面上文字为 label 的控件（模拟器的电视镜像也接受触摸）
function tap(label) {
  let xml = texts();
  if (!xml) xml = texts();
  const m = xml.match(new RegExp(`text="${label}"[^>]*bounds="\\[(\\d+),(\\d+)\\]\\[(\\d+),(\\d+)\\]"`));
  if (!m) throw new Error(`界面上找不到“${label}”`);
  sh(`adb shell input tap ${(+m[1] + +m[3]) >> 1} ${(+m[2] + +m[4]) >> 1}`);
}
// 重新启动 BB Cast 进程（打开时检查一次）。强行停止会让系统关掉无障碍、换掉默认输入法，直接设回来，不用 ADB 恢复（会弹调试授权框）
function relaunch() {
  sh(`adb shell am force-stop ${PKG}`);
  sh(`adb shell settings put secure enabled_accessibility_services ${PKG}/.BbAccessibilityService`);
  sh(`adb shell ime set ${PKG}/.BbIme`);
  sh(`adb shell am start -n ${PKG}/.MainActivity`);
}
const installedVersion = () => sh(`adb shell dumpsys package ${PKG} | grep -m1 versionName`).split('=')[1];
const top = () => sh('adb shell dumpsys activity activities | grep -m1 topResumedActivity || true');
function openAbout() {
  sh(`adb shell am start --activity-clear-top -n ${PKG}/.MainActivity`);
  execSync('sleep 1.5');
  sh('adb shell input keyevent DPAD_RIGHT');
  sh('adb shell input keyevent DPAD_CENTER');
  execSync('sleep 1.5');
  for (let i = 0; i < 5; i++) sh('adb shell input keyevent DPAD_DOWN');
  sh('adb shell input keyevent DPAD_CENTER');
  execSync('sleep 1.5');
}

// 在“关于”里把自动检查设成指定状态；点完确认真的变了（检查结果出来时按钮行会重新排版，点的坐标可能落空）
async function setAuto(on) {
  const want = on ? '自动检查新版本：开' : '自动检查新版本：关';
  const other = on ? '自动检查新版本：关' : '自动检查新版本：开';
  for (let i = 0; i < 3 && !screenHas(want); i++) {
    tap(other);
    await sleep(1000);
  }
  return screenHas(want);
}

sh(`adb shell cmd locale set-app-locales ${PKG} --locales zh-CN`);
// 覆盖安装会保留数据：上次测试可能把自动检查关掉了
latest = null;
relaunch();
await sleep(3000);
openAbout();
ok(await setAuto(true), '开始前自动检查是开着的');
const oldName = installedVersion();
const newName = versionName(NEW);

// 1. 有新版本：打开 BB Cast 后读一次 latest.json，主界面提醒（13.1、13.2）
publish('new.apk');
requests.length = 0;
relaunch();
ok(await until(() => screenHas(`有新版本 ${newName}`), 10000), `打开后主界面提醒“有新版本 ${newName}”`);
ok(requests.filter(r => r === '/latest.json').length === 1, `只请求了一次 latest.json：${JSON.stringify(requests)}`);

// 2. 校验不通过：不安装、删掉文件、显示原因（13.5）
for (const [what, file, over, reason] of [
  ['SHA-256 不符', 'new.apk', { sha256: '0'.repeat(64) }, '文件校验不通过'],
  ['大小不符', 'new.apk', { size: 1 }, '文件大小不对'],
  ['包名不是 BB Cast', 'other-package.apk', {}, '不是 BB Cast 的安装包'],
  ['版本不比当前高', 'old.apk', {}, '版本不比当前的新'],
]) {
  publish(file, over);
  relaunch();
  await until(() => screenHas('有新版本'), 10000);
  tap('更新');
  ok(await until(() => screenHas(`更新失败：${reason}`), 20000), `${what}：显示“更新失败：${reason}”`);
  ok(installedVersion() === oldName, `${what}：没有安装，仍是 ${oldName}`);
}

// 3. 另一把密钥签名：系统拒绝安装，推送记录显示签名冲突（13.6）
publish('other-key.apk', info(OTHER_KEY));
relaunch();
await until(() => screenHas('有新版本'), 10000);
tap('更新');
// 签名冲突可能在提交时就失败，也可能先弹系统安装确认；弹了就点安装
if (await until(() => top().includes('packageinstaller'), 15000)) {
  await sleep(800);
  sh('adb shell input keyevent DPAD_LEFT');
  sh('adb shell input keyevent DPAD_CENTER');
}
ok(await until(() => screenHas('签名冲突'), 20000), '另一把密钥签名的包：推送记录显示签名冲突');
ok(installedVersion() === oldName, `签名不对：没有安装，仍是 ${oldName}`);

// 4. 服务器出错：打开时不打扰用户，只记日志；手动“检查更新”显示原因（13.7）
latest = null;
relaunch();
await sleep(6000);
ok(!screenHas('有新版本') && !screenHas('更新失败'), '检查失败时主界面不提示');
openAbout();
tap('检查更新');
ok(await until(() => screenHas('更新失败：'), 15000), '“关于”里手动检查更新，显示失败原因');

// 5. 关掉自动检查：打开 BB Cast 不发任何请求（13.8）
ok(await setAuto(false), '“关于”里的开关变成“关”');
publish('new.apk');
requests.length = 0;
relaunch();
await sleep(6000);
ok(requests.length === 0, `关掉后打开 BB Cast 没有请求：${JSON.stringify(requests)}`);
openAbout();
tap('检查更新');
ok(await until(() => screenHas(`有新版本 ${newName}`), 15000), '关掉自动检查后，手动检查仍可用');
await sleep(1000);
ok(await setAuto(true), '自动检查重新打开');

// 6. 成功升级：下载、系统安装确认、服务自动恢复（13.4）
relaunch();
await until(() => screenHas('有新版本'), 10000);
tap('更新');
ok(await until(() => top().includes('packageinstaller'), 30000), '下载校验通过后弹出系统安装确认');
await sleep(800);
sh('adb shell input keyevent DPAD_LEFT');
sh('adb shell input keyevent DPAD_CENTER');
ok(await until(() => installedVersion() === newName, 30000), `安装成功，版本变成 ${newName}`);
ok(await until(() => sh(`adb shell pidof ${PKG} || true`) !== '', 30000), '升级后 30 秒内服务自动恢复运行');

console.log(failed ? `\n${failed} 项失败` : '\n全部通过');
process.exit(failed ? 1 : 0);
