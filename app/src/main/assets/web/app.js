import { authorize, api, tokenQuery } from './auth.js';
import { connect } from './link.js';
import { t, LANG, applyI18n } from './i18n.js';

applyI18n();

// 访问端网页：同一页面，按宽度和输入方式切换手机版 / 电脑版。
const $ = s => document.querySelector(s);
const $$ = s => document.querySelectorAll(s);

// 地址里的 p 指定起始页：电视键盘页的二维码带 p=input，从别的电视切过来时带切换前所在的页。
// authorize 会清掉地址栏里的 #，先读出来
const hashPage = new URLSearchParams(location.hash.slice(1)).get('p');
const startPage = ['upload', 'input', 'remote'].includes(hashPage) ? hashPage : null;

// ---------- 授权 ----------
const gate = $('#gate');
let countdown;
try {
  await authorize(() => {
    gate.className = 'gate waiting';
    $('#gateTitle').textContent = t('gate_allow_on_tv');
    $('#gateText').textContent = t('gate_prompt_on', location.hostname);
    let left = 60;
    const tick = () => { $('#gateCount').textContent = t('seconds', left); left = Math.max(0, left - 1); };
    tick();
    countdown = setInterval(tick, 1000);
  });
} catch (e) {
  clearInterval(countdown);
  gate.className = 'gate refused';
  $('#gateTitle').textContent = t('gate_denied');
  // 连不上电视时 fetch 抛 TypeError，原文对用户没有意义
  $('#gateText').textContent = e instanceof TypeError ? t('gate_unreachable') : e.denied ? t('gate_denied_note') : e.message;
  $('#gateCount').textContent = '';
  $('#gateRetry').hidden = false;
  $('#gateRetry').onclick = () => location.reload();
  throw e;
}
clearInterval(countdown);
gate.hidden = true;
$('#app').hidden = false;
$$('.diag').forEach(a => a.href = '/api/diag?' + tokenQuery());

// ---------- 布局与页面切换 ----------
// 不看 UA：iPad 的 Safari 会报成 Mac，电脑窗口拖窄后 UA 也不变
const deskQuery = matchMedia('(min-width: 900px) and (pointer: fine)');
const isDesk = () => deskQuery.matches;
deskQuery.addEventListener('change', () => document.body.classList.toggle('desk', isDesk()));
document.body.classList.toggle('desk', isDesk());

let page;
function go(p) {
  page = p;
  for (const s of $$('.panel')) s.classList.toggle('on', s.id === 'p-' + p);
  for (const b of $$('[data-page]')) b.setAttribute('aria-selected', b.dataset.page === p);
  renderTitle();
  // 电脑版遥控页常驻截屏大图，进来先截一张
  if (p === 'remote' && !lastShot && shotOk()) shoot();
}
$$('[data-page]').forEach(b => b.onclick = () => go(b.dataset.page));

// ---------- 局域网里的其他电视 ----------
// 列表来自电视的 NSD 发现。点了直接跳到那台电视的地址，停在同一页；那台电视第一次访问同样要授权。
// 电视名来自局域网里的其他设备，只用 textContent 写入，不拼进 HTML
let shownPeers = '';
function renderPeers() {
  const key = JSON.stringify(tv.peers);
  if (key === shownPeers) return;
  shownPeers = key;
  const links = cls => tv.peers.map(p => {
    const a = document.createElement('a');
    a.className = cls;
    a.innerHTML = '<svg class="ic"><use href="#i-tv"/></svg><span></span><i class="dt"></i>';
    a.querySelector('span').textContent = p.name;
    a.href = p.url;
    a.onclick = () => { a.href = `${p.url}#p=${page}`; };
    return a;
  });
  $('#sidePeers').replaceChildren(...links('si'));
  $('#tvMenuPeers').replaceChildren(...links('tvrow'));
  $('#tvPick').classList.toggle('multi', tv.peers.length > 0);
  if (!tv.peers.length) $('#tvMenu').hidden = true;
}
$('#tvPick').onclick = () => { $('#tvMenu').hidden = !$('#tvMenu').hidden; };

// ---------- 电视状态 ----------
let tv = null;
let online = false;
const feature = id => tv?.features.find(f => f.id === id);
const shotOk = () => feature('shot')?.state === 'OK';

function renderTitle() {
  const name = tv?.name ?? t('side_tv');
  $('#title').textContent = { upload: t('title_upload', name), input: t('nav_input'), remote: t('title_remote', name) }[page];
}

function render() {
  document.body.classList.toggle('off', !online);
  $$('.conn').forEach(e => e.textContent = online ? t('connected') : t('reconnecting'));
  if (!tv) return;
  $$('.tvname').forEach(e => e.textContent = tv.name);
  $$('.ver').forEach(e => e.textContent = 'BB Cast ' + tv.version);
  document.title = `BB Cast · ${tv.name}`;
  renderTitle();
  // 功能不可用时直接说明原因，避免用户点了没反应
  for (const el of $$('[data-feature]')) {
    const f = feature(el.dataset.feature);
    el.hidden = f.state === 'OK';
    el.classList.toggle('bad', f.state === 'BAD');
    el.querySelector('span').textContent = t('feature_down', f.name, f.note);
  }
  // 遥控方式：标准模式方向键走输入法，输入法不可用时退到无障碍；增强模式走 IP 控制或 ADB，连不上时方向键、菜单、电源都不可用。
  // 返回、主页两种方式都只走无障碍
  const r = tv.remote;
  const standard = r.mode === 'STANDARD';
  const enhancedDown = !standard && (r.connecting || r.error !== '');
  for (const e of $$('.mode')) {
    e.hidden = false;
    e.textContent = standard ? t('mode_standard') : t('mode_enhanced');
    e.className = 'mode' + (standard ? ' std' : enhancedDown ? ' warn' : '');
  }
  $('#pad').classList.toggle('dim', standard ? !tv.imeIsOurs && !tv.accessibilityOn : enhancedDown);
  $('.rk[data-key=MENU]').classList.toggle('dim', standard ? !tv.imeIsOurs : enhancedDown);
  $('#power').classList.toggle('dim', standard ? !tv.accessibilityOn : enhancedDown);
  for (const k of ['BACK', 'HOME']) $(`.rk[data-key=${k}]`).classList.toggle('dim', !tv.accessibilityOn);
  const remote = feature('remote');
  // 增强模式连不上时不悄悄退回标准模式：说明原因，由用户选“重试”或“用标准模式”
  remoteWarn = !standard && r.connecting ? [t('enhanced_connecting'), r.label]
    : enhancedDown ? [t('enhanced_down'), t('enhanced_down_note', r.label, r.error), true]
    : remote.state === 'OK' ? null : [t('keys_partly_down'), remote.note];
  if (!flashTimer) showToast(remoteWarn);
  $('#vol').classList.toggle('muted', tv.muted);
  $('#muteKey').classList.toggle('on', tv.muted);
  $('#volBar').style.width = tv.volume + '%';
  $('#volNum').textContent = tv.muted ? t('k_mute') : tv.volume;
  // 不能截屏时去掉刷新、查看大图这些入口；安卓 11 以下是永久不支持，无障碍没开是暂时的
  $('#shotMeta').hidden = $('#shotHint').hidden = !shotOk();
  if (!shotOk() && !shotUrl) {
    const span = document.createElement('span');
    span.append(tv.sdk < 30 ? t('shot_unsupported') : t('shot_unavailable'), document.createElement('br'), feature('shot').note);
    $('#bigshot').replaceChildren(span);
  }
  renderPushes();
  renderInput();
  renderPeers();
  // 打开页面时还没收到状态，不知道能不能截屏；收到后补截第一张
  if (page === 'remote' && !lastShot && shotOk()) shoot();
}

connect(s => { tv = s; render(); }, c => { online = c; render(); });

// ---------- 遥控 ----------
// 遥控面板底部的提示：功能受限时常驻
let remoteWarn = null;
// msg：[标题, 说明, 是否显示“重试 / 用标准模式”]
function showToast(msg) {
  $('#rtoast').hidden = !msg;
  if (!msg) return;
  $('#rtoastTitle').textContent = msg[0];
  $('#rtoastNote').textContent = msg[1];
  $('#rtoastActions').hidden = !msg[2];
}
$('#remoteRetry').onclick = () => api('/api/remote/retry', { method: 'POST' });
$('#remoteStandard').onclick = () => api('/api/remote/standard', { method: 'POST' });

// 按键没有生效时短暂提示 4 秒，之后恢复常驻的提示（如果有）
let flashTimer = null;
function flash(msg) {
  clearTimeout(flashTimer);
  showToast(msg);
  flashTimer = setTimeout(() => { flashTimer = null; showToast(remoteWarn); }, 4000);
}
function keyFailed(reason) {
  // 增强模式没连上时已有常驻提示，不再重复
  if (tv?.remote.mode !== 'STANDARD' && tv?.remote.error) return;
  flash(tv?.remote.mode === 'STANDARD'
    ? [t('std_unavailable'), t('std_unavailable_note', reason)]
    : [t('key_no_effect'), reason]);
}

// 按键依次发送，保证不乱序、不丢键；只有长按连发时，前一个还没发完就跳过这一次，松手后不会继续移动
let keyChain = Promise.resolve();
let backlog = 0;
function key(k, repeat = false) {
  if (repeat && backlog) return;
  backlog++;
  return keyChain = keyChain.then(async () => {
    const r = await (await api(`/api/key?key=${k}`, { method: 'POST' })).json();
    if (!r.ok) keyFailed(r.result);
  }).catch(() => {}).then(() => backlog--);
}

// 电源：误按了没法从网页开机，所以按一次先提示，3 秒内再按才待机
let powerArmed = 0;
$('#power').onclick = () => {
  if (Date.now() - powerArmed > 3000) {
    powerArmed = Date.now();
    $('#power').classList.add('arm');
    flash([t('power_again'), t('power_note')]);
    setTimeout(() => { if (Date.now() - powerArmed >= 3000) { powerArmed = 0; $('#power').classList.remove('arm'); } }, 3000);
    return;
  }
  powerArmed = 0;
  $('#power').classList.remove('arm');
  key('POWER');
};

// 方向键、音量支持按住连发：400 ms 后每 120 ms 一次
const holdable = new Set(['UP', 'DOWN', 'LEFT', 'RIGHT', 'VOL_UP', 'VOL_DOWN']);
for (const b of $$('[data-key]')) {
  const k = b.dataset.key;
  if (!holdable.has(k)) { b.onclick = () => key(k); continue; }
  let delay, repeat;
  const stop = () => { clearTimeout(delay); clearInterval(repeat); };
  b.addEventListener('pointerdown', e => {
    e.preventDefault();
    key(k);
    delay = setTimeout(() => repeat = setInterval(() => key(k, true), 120), 400);
  });
  for (const ev of ['pointerup', 'pointerleave', 'pointercancel']) b.addEventListener(ev, stop);
  // 键盘聚焦到按钮后按回车（无 pointer 事件）
  b.addEventListener('click', e => { if (e.detail === 0) key(k); });
}
$('#toInput').onclick = () => go('input');

// 电脑版：在遥控页直接用键盘控制电视；光标在输入框里时不触发
const KEYMAP = { ArrowUp: 'UP', ArrowDown: 'DOWN', ArrowLeft: 'LEFT', ArrowRight: 'RIGHT', Enter: 'OK', Escape: 'BACK', ' ': 'OK' };
document.addEventListener('keydown', e => {
  if (page !== 'remote' || !isDesk() || e.target.closest('input, textarea') || e.metaKey || e.ctrlKey || e.altKey) return;
  const k = KEYMAP[e.key];
  if (!k) return;
  e.preventDefault();
  // 按住键盘方向键时浏览器会自动重复 keydown，按长按连发处理
  key(k, e.repeat);
  const b = $(`.pad [data-key=${k}], .rk[data-key=${k}]`);
  b.classList.add('pressed');
  setTimeout(() => b.classList.remove('pressed'), 120);
});

// ---------- 截屏 ----------
let shotUrl = null;
let lastShot = 0;
async function shoot() {
  // 连续截屏间隔不短于 1 秒，防止误连点
  if (Date.now() - lastShot < 1000) return;
  lastShot = Date.now();
  for (const s of [$('#bigshot'), $('#sheetShot')]) s.classList.add('busy');
  try {
    const r = await api('/api/screenshot');
    if (!r.ok) throw new Error(await r.text());
    if (shotUrl) URL.revokeObjectURL(shotUrl);
    shotUrl = URL.createObjectURL(await r.blob());
    const time = new Date().toLocaleTimeString(LANG, { hour12: false });
    $('#bigshot').innerHTML = `<img src="${shotUrl}" alt="${t('tv_screen')}"><span class="tm num">${time}<span class="desk-only"> · ${t('tap_refresh')}</span></span>`;
    $('#sheetShot').innerHTML = `<img src="${shotUrl}" alt="${t('tv_screen')}">`;
    $('#sheetShot').href = shotUrl;
    $('#sheetTime').textContent = time;
    $('#save').href = shotUrl;
    $('#save').download = `${t('shot_file')}-${time.replace(/:/g, '')}.jpg`;
  } catch (e) {
    const msg = t('shot_failed', e instanceof TypeError ? t('disconnected') : e.message);
    const big = document.createElement('span');
    big.append(msg, document.createElement('br'), t('tap_retry'));
    $('#bigshot').replaceChildren(big);
    const small = document.createElement('span');
    small.textContent = msg;
    $('#sheetShot').replaceChildren(small);
  } finally {
    for (const s of [$('#bigshot'), $('#sheetShot')]) s.classList.remove('busy');
  }
}
$('#bigshot').onclick = () => shotOk() && shoot();
function sheet(open) { $('#sheet').hidden = $('#mask').hidden = !open; }
// 手机版：看大图、存储
$('#viewShot').onclick = () => { if (shotUrl) sheet(true); else if (shotOk()) { sheet(true); shoot(); } };
$('#again').onclick = shoot;
$('#mask').onclick = () => sheet(false);
$('.grab').onclick = () => sheet(false);

// ---------- 输入 ----------
// 输入框里的文字实时显示在电视输入框里（还没上屏，可以继续改）；“发送”才真正上屏
const ta = $('#text');
const hint = $('#inputHint');
let textChain = Promise.resolve();
const queueText = fn => textChain = textChain.then(fn).catch(e => hint.textContent = e instanceof TypeError ? t('disconnected') : e.message);

async function text(value, composing) {
  const r = await api(`/api/text?composing=${composing ? 1 : 0}`, { method: 'POST', body: value });
  if (!r.ok) throw new Error(await r.text());
  // 失败时显示原因；“还没有打开输入框”上方的状态行已经写了
  const { ok, result } = await r.json();
  hint.textContent = ok || !tv.input.active ? '' : result;
}

// 电视输入框的状态（TvState.input）
let lastSession = null;
let wasActive = false;
function renderInput() {
  const i = tv.input;
  const tag = $('#tvInput');
  tag.className = 'tag' + (i.active ? ' ok' : '');
  tag.querySelector('span').textContent = !i.active ? t('no_input') : i.password ? t('input_password') : t('input_waiting');
  tag.querySelector('small').textContent = i.active ? i.action : '';
  // 电视输入框里现在的文字：手机框空着时按“退格”删的就是这些
  $('#tvText').hidden = !i.active || i.password || !i.text;
  $('#tvText').textContent = t('tv_text', i.text);
  ta.classList.toggle('password', i.active && i.password);
  // 输入框结束、换了一个，或者电视键盘接着打字：手机上还没发送的字电视那边已经确认下来了，
  // 手机框要清空，否则下次同步会重复一遍
  if (lastSession !== null && i.session !== lastSession) ta.value = '';
  lastSession = i.session;
  // 电视上点开输入框时自动切到“输入”
  if (i.active && !wasActive && page !== 'input') go('input');
  wasActive = i.active;
}

// 打字很快时只同步最新内容，不逐字排队
let syncQueued = false;
function sync() {
  if (syncQueued) return;
  syncQueued = true;
  queueText(() => { syncQueued = false; return text(ta.value, true); });
}
// 拼音输入过程中不同步，电视上只出现最终的汉字
let composing = false;
ta.addEventListener('compositionstart', () => composing = true);
ta.addEventListener('compositionend', () => { composing = false; sync(); });
ta.addEventListener('input', () => { if (!composing) sync(); });

const RECENT = 'bbcast-recent';
let recent = JSON.parse(localStorage.getItem(RECENT) ?? '[]');
function renderRecent() {
  const box = $('#recent');
  box.replaceChildren(...recent.map(t => {
    const b = document.createElement('button');
    b.textContent = t;
    b.onclick = () => { ta.value = t; sync(); };
    return b;
  }));
  $('#recentTitle').hidden = !recent.length;
}
renderRecent();
$('#clearRecent').onclick = () => { recent = []; localStorage.removeItem(RECENT); renderRecent(); };

function commit() {
  const value = ta.value;
  ta.value = '';
  if (!value) return;
  queueText(() => text(value, false));
  // 密码框的内容不保存
  if (tv.input.password) return;
  recent = [value, ...recent.filter(t => t !== value)].slice(0, 3);
  localStorage.setItem(RECENT, JSON.stringify(recent));
  renderRecent();
}
$('#send').onclick = commit;
$('#tEnter').onclick = () => { commit(); queueText(() => key('ENTER')); };
// 手机框里还有字时删手机框里的；空了再删电视输入框里已经上屏的
$('#tBack').onclick = () => {
  if (ta.value) { ta.value = [...ta.value].slice(0, -1).join(''); sync(); } else queueText(() => key('DEL'));
};
// 清空电视输入框里的全部文字（包括电视键盘打的），手机框也一起清空
$('#tClear').onclick = () => {
  ta.value = '';
  queueText(async () => {
    const r = await api('/api/text/clear', { method: 'POST' });
    const { ok, result } = await r.json();
    hint.textContent = ok || !tv.input.active ? '' : result;
  });
};
$('#tPaste').onclick = async () => {
  // 剪贴板接口只在 https 或 localhost 下可用，局域网 http 地址读不到
  if (!navigator.clipboard?.readText) {
    hint.textContent = t('clipboard_unavailable');
    ta.focus();
    return;
  }
  try { ta.value += await navigator.clipboard.readText(); sync(); } catch { hint.textContent = t('clipboard_denied'); }
};
// 电脑版：回车发送，Shift+回车换行
ta.addEventListener('keydown', e => {
  if (isDesk() && e.key === 'Enter' && !e.shiftKey && !e.isComposing) { e.preventDefault(); commit(); }
});

// ---------- 上传 ----------
// 列表就是电视上的推送记录（所有页面看到的一样）；本页正在传的文件叠加实时进度和“取消”。
// 一次选的多个文件先整批请电视确认（设计稿“接收 3 个安装包？”），确认后一个个上传
const fileInput = $('#file');
$('#drop').onclick = () => fileInput.click();
fileInput.onchange = () => { addFiles([...fileInput.files]); fileInput.value = ''; };

const pushHint = $('#pushHint');
const rejected = []; // 不是 APK 的文件，只在本页显示
const queue = []; // 已确认、等待上传：{ id, file }
const mine = new Set(); // 本页确认过的记录，可以取消
const progress = {}; // 记录 id → 本页上传进度
let current = null; // 正在上传：{ id, xhr }

// 与电视端 Ui.mb 一致：不到 1 MB 的显示 KB
const mb = n => n < 1048576 ? Math.ceil(n / 1024) + ' KB' : (n / 1048576).toFixed(1) + ' MB';
// 与电视端 Ui.day 一致：今天“21:02”，昨天“昨天”，更早“11-17”
function day(time) {
  const d = new Date(time), now = new Date();
  const pad = n => String(n).padStart(2, '0');
  const days = (new Date(now.toDateString()) - new Date(d.toDateString())) / 86400000;
  return days === 0 ? `${pad(d.getHours())}:${pad(d.getMinutes())}` : days === 1 ? t('yesterday') : `${pad(d.getMonth() + 1)}-${pad(d.getDate())}`;
}
// 与电视端 Ui.appColors 一致
const color = name => [...name].reduce((h, c) => h + c.charCodeAt(0), 0) % 6;

async function addFiles(files) {
  pushHint.textContent = '';
  const apks = files.filter(f => /\.apk$/i.test(f.name));
  for (const f of files) if (!apks.includes(f)) rejected.unshift(f.name);
  renderPushes();
  if (!apks.length) return;
  const r = await api('/api/push', { method: 'POST', body: JSON.stringify({ files: apks.map(f => ({ name: f.name, size: f.size })) }) });
  const body = await r.json();
  // 电视拒绝时记录里会写“电视已拒绝”；弹不出确认、空间不足等没有记录，在这里说明
  if (!r.ok) { pushHint.textContent = body.reason; return; }
  body.ids.forEach((id, i) => { mine.add(id); queue.push({ id, file: apks[i] }); });
  next();
}

function next() {
  if (current || !queue.length) return;
  const { id, file } = queue.shift();
  const xhr = new XMLHttpRequest();
  current = { id, xhr };
  progress[id] = 0;
  const done = () => { delete progress[id]; current = null; renderPushes(); next(); };
  xhr.open('POST', `/api/push/${id}?` + tokenQuery());
  xhr.upload.onprogress = e => { progress[id] = Math.floor(e.loaded / e.total * 100); renderPushes(); };
  xhr.onload = () => { if (xhr.status === 401) location.reload(); done(); };
  xhr.onerror = xhr.onabort = done;
  xhr.send(file);
}

function cancel(id) {
  api(`/api/push/${id}/cancel`, { method: 'POST' });
  const i = queue.findIndex(q => q.id === id);
  if (i >= 0) queue.splice(i, 1);
  if (current?.id === id) current.xhr.abort();
}

// 打开已安装的应用 / 把被关掉的安装确认页再弹出来，都在电视上发生
async function pushAction(id, action) {
  const r = await api(`/api/push/${id}/${action}`, { method: 'POST' });
  pushHint.textContent = (await r.json()).result;
}

// 清除推送记录：电视上只清已结束的，本页被拒绝的非 APK 一起清掉
$('#clearPushes').onclick = () => {
  rejected.length = 0;
  api('/api/pushes/clear', { method: 'POST' });
  renderPushes();
};

function renderPushes() {
  const rows = rejected.map(name => ({ name, cls: 'bad', small: t('not_apk_small', name), status: t('not_apk'), size: '', end: 'xc' }));
  for (const p of tv?.pushes ?? []) {
    const pct = progress[p.id];
    const uploading = pct !== undefined;
    // 已安装：能打开的显示大小和时间；没有桌面入口、已卸载的显示原因
    const ok = p.status === 'INSTALLED' && p.action === 'OPEN';
    const status = uploading ? t('uploading', pct) : ok ? day(p.time) : p.note;
    rows.push({
      ...p, pct, status, size: mb(p.size),
      small: ok ? `${mb(p.size)} · ${day(p.time)}` : status,
      cls: p.status === 'FAILED' ? 'bad' : ok ? 'ok' : '',
      end: p.status === 'FAILED' ? 'xc' : p.status === 'INSTALLED' && p.action !== 'NONE' ? 'checkc' : '',
      cancel: mine.has(p.id) && (p.status === 'QUEUED' || p.status === 'UPLOADING'),
    });
  }
  $('#pushHead').hidden = !rejected.length && !(tv?.pushes ?? []).some(p => p.status === 'INSTALLED' || p.status === 'FAILED');
  $('#files').replaceChildren(...rows.map(r => {
    const el = document.createElement('div');
    el.className = 'row ' + r.cls;
    el.innerHTML = `<span class="ap2 c${color(r.name)}"></span><span style="min-width:0"><b></b>${r.pct !== undefined ? `<div class="pb"><i style="width:${r.pct}%"></i></div>` : ''}<small></small></span>
      <span class="size num"></span><span class="pct num"></span><span class="end">${r.end ? `<svg class="ic"><use href="#i-${r.end}"/></svg>` : ''}</span>`;
    el.querySelector('.ap2').textContent = [...r.name][0]?.toUpperCase() ?? '';
    el.querySelector('b').textContent = r.name;
    el.querySelector('small').textContent = r.small;
    el.querySelector('.size').textContent = r.size;
    el.querySelector('.pct').textContent = r.status;
    const end = el.querySelector('.end');
    if (r.cancel) end.append(button(t('cancel'), 'wbtn', () => cancel(r.id)));
    if (r.action === 'OPEN') end.append(button(t('open'), 'obtn', () => pushAction(r.id, 'open')));
    if (r.action === 'NO_LAUNCHER') end.append(button(t('open'), 'obtn', null));
    if (r.action === 'INSTALL') end.append(button(t('install'), 'obtn', () => pushAction(r.id, 'install')));
    return el;
  }));
}

function button(text, cls, onclick) {
  const b = document.createElement('button');
  b.className = cls;
  b.textContent = text;
  b.disabled = !onclick;
  if (onclick) b.onclick = onclick;
  else b.title = t('no_launcher');
  return b;
}

// 电脑版：整个窗口都能拖入文件
let dragDepth = 0;
const hasFiles = e => e.dataTransfer?.types.includes('Files');
window.addEventListener('dragenter', e => { if (hasFiles(e)) { dragDepth++; $('#dropmask').hidden = false; } });
window.addEventListener('dragleave', e => { if (hasFiles(e) && --dragDepth === 0) $('#dropmask').hidden = true; });
window.addEventListener('dragover', e => { if (hasFiles(e)) e.preventDefault(); });
window.addEventListener('drop', e => {
  if (!hasFiles(e)) return;
  e.preventDefault();
  dragDepth = 0;
  $('#dropmask').hidden = true;
  go('upload');
  addFiles([...e.dataTransfer.files]);
});

go(startPage ?? (isDesk() ? 'upload' : 'remote'));
