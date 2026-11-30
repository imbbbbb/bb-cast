// 稳定性测试：连续运行 24 小时，每小时做一次推送、输入和遥控，都要成功，服务进程不能被杀（进程号不变）。
// 先 adb forward tcp:16688 tcp:6688，电视停在 BB Cast 主界面，BB Cast 为默认输入法、无障碍已开启；先用 tools/make-test-apks.sh /tmp/bb-apks 生成测试 APK。
// 只用接口，不开浏览器。用法：node tools/soak-test.mjs [轮数，默认 24] [间隔分钟，默认 60]
import { execSync } from 'node:child_process';
import { readFileSync } from 'node:fs';

const BASE = 'http://localhost:16688';
const ROUNDS = Number(process.argv[2] ?? 24);
const MINUTES = Number(process.argv[3] ?? 60);
const APK = '/tmp/bb-apks/launcher-v2.apk';
const sleep = ms => new Promise(r => setTimeout(r, ms));
const sh = cmd => execSync(cmd, { env: process.env }).toString().trim();
const key = (...ks) => ks.forEach(k => sh(`adb shell input keyevent ${k}`));
const log = (...a) => console.log(new Date().toISOString().slice(0, 19), ...a);
const pid = () => sh('adb shell pidof com.bbcast.tv || true');
const pss = () => sh(`adb shell dumpsys meminfo com.bbcast.tv | grep "TOTAL PSS" || true`).split(/\s+/)[2];
const top = () => sh('adb shell dumpsys activity activities | grep -m1 topResumedActivity || true');
async function until(fn, ms) {
  for (const end = Date.now() + ms; Date.now() < end; await sleep(300)) if (await fn()) return true;
  return false;
}

// 扫电视上的二维码换令牌
sh('adb shell am start --activity-clear-top -n com.bbcast.tv/.MainActivity');
await sleep(2000);
sh('adb exec-out screencap -p > /tmp/bb-soak-qr.png');
const jar = sh(`find ${process.env.HOME}/.gradle/caches/modules-2 -name core-3.5.4.jar | head -1`);
const qr = new URL(sh(`java -cp ${jar} ${new URL('./QrDecode.java', import.meta.url).pathname} /tmp/bb-soak-qr.png`));
const { token } = await (await fetch(`${BASE}/api/pair`, { method: 'POST', body: JSON.stringify({ key: qr.hash.replace('#k=', '') }) })).json();
const api = (path, init = {}) => fetch(`${BASE}${path}`, { ...init, headers: { 'X-BB-Token': token } });
// 推送记录只通过实时连接推给网页：保持一条连接，记下最新状态；断了就重连
let latest = null;
(function connect() {
  const ws = new WebSocket(`ws://localhost:16688/ws?t=${token}`);
  ws.onmessage = e => { const m = JSON.parse(e.data); if (m.type === 'state') latest = m; };
  ws.onclose = () => setTimeout(connect, 2000);
})();

// 遥控：主页后按 5 次“下”，接口都返回生效
async function remote() {
  const results = [];
  for (const k of ['HOME', 'DOWN', 'DOWN', 'DOWN', 'DOWN', 'DOWN']) {
    results.push((await (await api(`/api/key?key=${k}`, { method: 'POST' })).json()).ok);
    await sleep(300);
  }
  return results.every(Boolean) ? '' : `按键未生效 ${JSON.stringify(results)}`;
}

// 输入：打开系统的“设备名称 → 输入自定义名称”输入框，远程发一串文字，读输入框内容核对
async function input(n) {
  sh('adb shell am force-stop com.android.tv.settings');
  sh('adb shell am start -a android.settings.DEVICE_NAME');
  await sleep(2000);
  key('DPAD_CENTER');
  await sleep(1500);
  key(...Array(8).fill('DPAD_DOWN'), 'DPAD_CENTER');
  await sleep(2000);
  const word = `soak${n}`;
  await api('/api/text/clear', { method: 'POST' });
  const r = await (await api('/api/text?composing=0', { method: 'POST', body: word })).json();
  await sleep(800);
  sh('adb shell uiautomator dump /sdcard/bb-soak.xml >/dev/null');
  const shown = sh('adb shell cat /sdcard/bb-soak.xml').includes(`text="${word}"`);
  key('BACK', 'BACK', 'BACK');
  sh('adb shell am force-stop com.android.tv.settings');
  return shown ? '' : `输入框里没有 ${word}（${r.result}）`;
}

// 推送：请求确认 → 电视上按“接收并安装” → 上传 → 系统安装确认页选“安装” → 记录变成已安装
async function push() {
  try { sh('adb uninstall com.bbcast.testapp'); } catch {}
  const body = readFileSync(APK);
  const req = api('/api/push', { method: 'POST', body: JSON.stringify({ files: [{ name: 'launcher-v2.apk', size: body.length }] }) });
  await sleep(1500);
  key('DPAD_CENTER');
  const r = await (await req).json();
  if (!r.ids) return `电视没有接收：${r.reason}`;
  const id = r.ids[0];
  const up = await api(`/api/push/${id}`, { method: 'POST', body });
  if (!up.ok) return `上传失败：${(await up.json()).reason}`;
  if (!await until(() => top().includes('packageinstaller'), 10000)) return '没有弹出系统安装确认页';
  await sleep(800);
  key('DPAD_LEFT', 'DPAD_CENTER');
  let p;
  await until(async () => (p = latest.pushes.find(x => x.id === id)).status === 'INSTALLED' || p.status === 'FAILED', 30000);
  return p.status === 'INSTALLED' ? '' : `推送结束状态 ${p.status} ${p.note}`;
}

const pid0 = pid();
log(`开始：${ROUNDS} 轮，间隔 ${MINUTES} 分钟，进程 ${pid0}，PSS ${pss()} KB`);
let failed = 0;
for (let n = 1; n <= ROUNDS; n++) {
  sh('adb shell am start --activity-clear-top -n com.bbcast.tv/.MainActivity');
  await sleep(1500);
  const errors = [await push(), await input(n), await remote()].filter(Boolean);
  const now = pid();
  if (now !== pid0) errors.push(`进程号变了：${pid0} → ${now || '没有进程'}`);
  if (errors.length) failed++;
  log(`第 ${n} 轮 ${errors.length ? '✗ ' + errors.join('；') : '✓ 推送、输入、遥控都成功'}，PSS ${pss()} KB`);
  if (n < ROUNDS) await sleep(MINUTES * 60_000);
}
log(failed ? `${failed} 轮失败` : '全部通过');
process.exit(failed ? 1 : 0);
