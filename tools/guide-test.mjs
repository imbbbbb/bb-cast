// 首次引导测试：清空 BB Cast 的数据、撤掉各项权限，模拟刚装好；用遥控器走完五步，界面文字用 uiautomator 读。
// 会清空应用数据（已授权设备、推送记录），结束时把输入法、无障碍、安装、定位都恢复成开着，留给其他测试。
// 用法：node tools/guide-test.mjs
import { execSync } from 'node:child_process';

const PKG = 'com.bbcast.tv';
const sh = cmd => execSync(cmd, { env: process.env }).toString().trim();
const sleep = ms => new Promise(r => setTimeout(r, ms));
const key = k => { sh(`adb shell input keyevent ${k}`); execSync('sleep 0.4'); };
let failed = 0;
const ok = (cond, msg) => { if (!cond) failed++; console.log(cond ? '✓' : '✗', msg); };
async function until(fn, ms) {
  for (const end = Date.now() + ms; Date.now() < end; await sleep(300)) if (await fn()) return true;
  return false;
}
const focus = () => sh('adb shell dumpsys window | grep mCurrentFocus');
// 屏幕上的文字和获得焦点的控件
function screen() {
  // 先删旧文件：dump 失败时不会读到上一次的内容
  sh('adb shell rm -f /sdcard/ui.xml');
  sh('adb shell uiautomator dump /sdcard/ui.xml >/dev/null');
  const xml = sh('adb shell cat /sdcard/ui.xml');
  const texts = [...xml.matchAll(/text="([^"]*)"/g)].map(m => m[1]).filter(Boolean);
  const focused = xml.match(/text="([^"]*)"[^>]*focused="true"/)?.[1] ?? '';
  return { texts, focused, has: s => texts.some(t => t.includes(s)) };
}
let sawAdbDialog = false;
const watch = () => { if (focus().includes('UsbDebugging')) sawAdbDialog = true; };

// 模拟刚装好：清数据、换回系统键盘、关无障碍、撤销安装和定位权限
sh(`adb shell pm clear ${PKG}`);
// 清空数据会把按应用设置的语言也清掉（模拟器实测），测试断言的是简体中文，重设一次
sh('adb shell cmd locale set-app-locales com.bbcast.tv --locales zh-CN');
sh('adb shell ime set com.google.android.inputmethod.latin/com.android.inputmethod.latin.LatinIME');
sh('adb shell settings put secure enabled_accessibility_services null');
// 用 deny 而不是 default：default 时系统设置页可能把开关显示成已打开，测试一按反而变成拒绝，系统随即杀掉 BB Cast（模拟器实测）
sh(`adb shell appops set ${PKG} REQUEST_INSTALL_PACKAGES deny`);
sh(`adb shell pm revoke ${PKG} android.permission.ACCESS_FINE_LOCATION`);
sh(`adb shell am start -n ${PKG}/.MainActivity`);
ok(await until(() => focus().includes('GuideActivity'), 5000), '第一次打开直接进入首次引导');
await sleep(1500);
watch();

// 1. 输入法：没设好时焦点在去设置的按钮上；用别的方式设好后自动打勾，焦点移到“继续”
let s = screen();
ok(s.has('设 BB Cast 为默认输入法') && s.has('还没设为默认'), `第 1 步：${s.texts.slice(0, 3).join(' / ')}`);
ok(s.focused === '打开键盘设置', `没设好时焦点在“${s.focused}”`);
sh(`adb shell ime set ${PKG}/.BbIme`);
ok(await until(() => { s = screen(); return s.has('已设好') && s.focused === '继续'; }, 4000), `设好后打勾、焦点到“继续”：${s.focused}`);
key('DPAD_CENTER');
await sleep(1000);

// 2. 无障碍（刚装好不会用 ADB 自动开启，也就不会弹调试授权框）
watch();
s = screen();
ok(s.has('开启 BB Cast 无障碍服务') && s.has('还没开启'), '第 2 步：无障碍，还没开启');
ok(s.has('用 ADB 一键开启'), '调试已打开时有“用 ADB 一键开启”');
sh(`adb shell settings put secure enabled_accessibility_services ${PKG}/.BbAccessibilityService`);
ok(await until(() => { s = screen(); return s.has('已开启') && s.focused === '继续'; }, 4000), '开启后打勾');
key('DPAD_CENTER');
await sleep(1000);

// 3. 安装应用：按钮打开的是系统的“安装未知应用”页
s = screen();
ok(s.has('允许 BB Cast 安装应用') && s.has('还没允许'), '第 3 步：安装应用，还没允许');
key('DPAD_CENTER');
ok(await until(() => focus().includes('ExternalSourcesActivity'), 4000), '“打开设置”进入系统的安装未知应用页');
// 设置页刚出现时焦点可能还没落到开关上，按了没反应（模拟器实测，时有时无）
await sleep(1000);
key('DPAD_CENTER'); // 打开开关
key('BACK');
ok(await until(() => { s = screen(); return s.has('已允许') && s.focused === '继续'; }, 4000), `回来后打勾，焦点到“继续”：${s.texts.slice(0, 3).join(' / ')}，焦点在“${s.focused}”`);
key('DPAD_CENTER');
await sleep(1000);

// 4. 定位：系统权限弹窗
s = screen();
ok(s.has('允许读取 Wi-Fi 名称'), '第 4 步：定位');
key('DPAD_CENTER');
await sleep(1500);
key('DPAD_CENTER'); // 弹窗里默认焦点在“使用应用时允许”
ok(await until(() => { s = screen(); return s.has('已允许') && s.focused === '继续'; }, 4000), '允许后打勾');
key('DPAD_CENTER');
await sleep(1000);

// 5. 遥控方式，“完成”回到主界面
s = screen();
ok(s.has('选择遥控方式') && s.has('标准') && s.has('增强') && s.focused === '完成', `第 5 步：遥控方式，焦点在“${s.focused}”`);
key('DPAD_CENTER');
ok(await until(() => focus().includes('MainActivity'), 3000), '“完成”后回到主界面');
watch();
ok(!sawAdbDialog, '整个过程没有弹出调试授权框');

// 6. 再打开不再进入引导
sh(`adb shell am force-stop ${PKG}`);
sh(`adb shell settings put secure enabled_accessibility_services ${PKG}/.BbAccessibilityService`);
sh(`adb shell ime set ${PKG}/.BbIme`);
sh(`adb shell am start -n ${PKG}/.MainActivity`);
await sleep(2500);
ok(focus().includes('MainActivity'), '走完以后再打开，直接是主界面');

console.log(failed ? `\n${failed} 项失败` : '\n全部通过');
process.exit(failed ? 1 : 0);
