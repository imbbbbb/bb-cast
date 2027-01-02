import { authorize, api, tokenQuery } from './auth.js';
import { connect } from './link.js';
import { t, LANG, applyI18n } from './i18n.js';

applyI18n();

// 访问端网页：同一页面，按宽度和输入方式切换手机版 / 电脑版。
const $ = s => document.querySelector(s);
const $$ = s => document.querySelectorAll(s);

// 地址里的 p 指定起始页；同时在 authorize 清掉地址栏前提取 PWA Web Share Target 分享参数
const initQuery = new URLSearchParams(location.search);
const startParam = initQuery.get('p') ?? new URLSearchParams(location.hash.slice(1)).get('p');
const shareRawUrl = initQuery.get('share_url') || '';
const shareRawText = initQuery.get('share_text') || '';
const shareRawTitle = initQuery.get('share_title') || '';
const sharedUrlMatch = (shareRawUrl || shareRawText).match(/https?:\/\/\S+/i)?.[0] || '';
const sharedText = !sharedUrlMatch ? (shareRawText || shareRawTitle).trim() : '';
const startPage = ['upload', 'input', 'remote', 'apps'].includes(startParam) ? startParam
  : sharedUrlMatch ? 'upload'
  : sharedText ? 'input'
  : null;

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
const tpad = $('#tpad');
const fileInput = $('#file');
const syncLayout = () => {
  document.body.classList.toggle('desk', isDesk());
  tpad.dataset.hint = t(isDesk() ? 'touch_desk_hint' : 'touch_hint');
  // 支持任意安装包（.apk/.apks/.xapk/.apkm）与普通文件，统一不设 accept 过滤
  fileInput.removeAttribute('accept');
};
deskQuery.addEventListener('change', syncLayout);
syncLayout();

let page;
let rmode = 'keys';
let ws = null;
const SHOT_OPEN = 'bbcast-shot-open';
let shotOpen = localStorage.getItem(SHOT_OPEN) === '1';
function syncShotCol() {
  $('#shotCol').classList.toggle('collapsed', !shotOpen);
  $('#shotToggle').setAttribute('aria-expanded', String(shotOpen));
  $('#shotToggleLabel').textContent = !tv ? '' : !shotOk() ? t('shot_collapse_unavail') : t(shotOpen ? 'shot_collapse' : 'shot_expand');
}
$('#shotToggle').onclick = () => {
  shotOpen = !shotOpen;
  localStorage.setItem(SHOT_OPEN, shotOpen ? '1' : '0');
  syncShotCol();
  if (shotOpen && !lastShot && shotOk()) shoot();
};

function go(p) {
  const wasRemote = page === 'remote';
  page = p;
  for (const s of $$('.panel')) s.classList.toggle('on', s.id === 'p-' + p);
  for (const b of $$('[data-page]')) b.setAttribute('aria-selected', b.dataset.page === p);
  renderTitle();
  if (rmode === 'touch' && p !== (wasRemote ? 'remote' : '')) {
    ws?.send({ type: 'mouse', op: p === 'remote' ? 'open' : 'close' });
  }
  // 电脑版常驻截屏大图，手机版仅在已展开时自动截屏
  if (p === 'remote' && !lastShot && shotOk() && (isDesk() || shotOpen)) shoot();
  if (p === 'upload') loadSavedFiles(true);
  if (p === 'apps') loadApps();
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
  if (appsLoaded) renderApps();
}
$('#tvPick').onclick = () => { $('#tvMenu').hidden = !$('#tvMenu').hidden; };

// ---------- 电视状态 ----------
let tv = null;
let online = false;
const feature = id => tv?.features.find(f => f.id === id);
const shotOk = () => feature('shot')?.state === 'OK';

function renderTitle() {
  const name = tv?.name ?? t('side_tv');
  $('#title').textContent = { upload: t('title_upload', name), input: t('nav_input'), remote: t('title_remote', name), apps: t('title_apps', name) }[page];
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
  tpad.classList.toggle('dim', !tv.accessibilityOn || (r.mode === 'ADB' && enhancedDown));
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
  syncShotCol();
  if (!shotOk() && !shotUrl) {
    const span = document.createElement('span');
    span.append(tv.sdk < 30 ? t('shot_unsupported') : t('shot_unavailable'), document.createElement('br'), feature('shot').note);
    $('#bigshot').replaceChildren(span);
  }
  const abis = tv.abis ?? [];
  const tvArch = $('#tvArch');
  if (abis.length) {
    const has64 = abis.includes('arm64-v8a'), has32 = abis.includes('armeabi-v7a') || abis.includes('armeabi');
    tvArch.hidden = false;
    tvArch.classList.toggle('ok', has64 && has32);
    tvArch.querySelector('span').textContent = !has64 && has32 ? t('arch_tip_32_only')
      : has64 && has32 ? t('arch_tip_64_32')
      : has64 ? t('arch_tip_64_only')
      : t('arch_tip_other', abis.join(' / '));
  } else tvArch.hidden = true;
  renderPushes();
  renderInput();
  renderPeers();
  renderSleep();
  if (favAppPkgs.length && !appsLoaded) loadApps(true);
  else renderFavApps();
  if (page === 'upload') maybeReloadSaved();
  if (page === 'apps' && appsLoaded && tv.appsGen !== lastAppsGen) loadApps(true);
  // 打开页面时还没收到状态，不知道能不能截屏；收到后补截第一张（手机版仅在展开态）
  if (page === 'remote' && !lastShot && shotOk() && (isDesk() || shotOpen)) shoot();
}

ws = connect(
  s => { tv = s; render(); },
  c => { online = c; render(); if (c && page === 'remote' && rmode === 'touch') ws.send({ type: 'mouse', op: 'open' }); },
  m => { if (m.type === 'mouseError') mouseFailed(m.reason); },
);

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
function mouseFailed(reason) {
  if (tv?.remote.mode !== 'STANDARD' && tv?.remote.error) return;
  flash(tv?.remote.mode === 'STANDARD'
    ? [t('std_unavailable'), t('std_unavailable_note', reason)]
    : [t('touch_no_effect'), reason]);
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

// ---------- 睡眠定时待机 ----------
const SLEEP_STEPS = [30, 60, 90, 0];
function renderSleep() {
  const at = tv?.sleepAt ?? 0;
  const leftMin = at > Date.now() ? Math.max(1, Math.ceil((at - Date.now()) / 60000)) : 0;
  $('#sleepBtn').classList.toggle('on', leftMin > 0);
  $('#sleepLabel').textContent = leftMin > 0 ? t('sleep_left', leftMin) : t('sleep_off');
}
$('#sleepBtn').onclick = async () => {
  const at = tv?.sleepAt ?? 0;
  const cur = at > Date.now() ? Math.ceil((at - Date.now()) / 60000) : 0;
  const next = cur <= 0 ? 30 : cur <= 35 ? 60 : cur <= 65 ? 90 : 0;
  try {
    const r = await (await api(`/api/sleep?minutes=${next}`, { method: 'POST' })).json();
    if (tv) tv.sleepAt = r.sleepAt ?? 0;
    renderSleep();
    flash([r.result || '', '']);
  } catch {}
};
setInterval(renderSleep, 30000);

// ---------- 触控板（虚拟鼠标） ----------
function setRmode(m) {
  if (rmode === m) return;
  rmode = m;
  $('#p-remote').classList.toggle('touch', m === 'touch');
  $('#pad').hidden = m === 'touch';
  tpad.hidden = m !== 'touch';
  for (const b of $$('[data-rmode]')) b.setAttribute('aria-selected', b.dataset.rmode === m);
  ws.send({ type: 'mouse', op: m === 'touch' ? 'open' : 'close' });
}
$$('[data-rmode]').forEach(b => b.onclick = () => setRmode(b.dataset.rmode));
document.addEventListener('visibilitychange', () => {
  if (document.visibilityState === 'hidden' && rmode === 'touch') ws.send({ type: 'mouse', op: 'close' });
});

// 封锁浏览器长按复制/选择菜单与图片拖拽
for (const ev of ['contextmenu', 'selectstart', 'dragstart']) {
  tpad.addEventListener(ev, e => e.preventDefault());
}

let pendX = 0, pendY = 0, pendScroll = 0, rafId = 0;
function flushMouse() {
  rafId = 0;
  const dx = Math.trunc(pendX), dy = Math.trunc(pendY);
  if (dx || dy) {
    pendX -= dx; pendY -= dy;
    ws.send({ type: 'mouse', op: 'move', dx, dy });
  }
  if (pendScroll) {
    const s = pendScroll; pendScroll = 0;
    ws.send({ type: 'mouse', op: 'scroll', dy: s });
  }
}
function queueMove(dx, dy) {
  pendX += dx; pendY += dy;
  if (!rafId) rafId = requestAnimationFrame(flushMouse);
}
function queueScroll(step) {
  pendScroll += step;
  if (!rafId) rafId = requestAnimationFrame(flushMouse);
}
function setSpot(cx, cy) {
  const r = tpad.getBoundingClientRect();
  tpad.style.setProperty('--tx', `${cx - r.left}px`);
  tpad.style.setProperty('--ty', `${cy - r.top}px`);
}

let tState = null;
tpad.addEventListener('touchstart', e => {
  e.preventDefault();
  tpad.classList.add('active');
  if (e.touches.length === 1 && !tState) {
    const p = e.touches[0];
    setSpot(p.clientX, p.clientY);
    const now = performance.now();
    tState = {
      id: p.identifier, startX: p.clientX, startY: p.clientY, lastX: p.clientX, lastY: p.clientY,
      startT: now, lastT: now, moved: false, multi: false, holding: false, scrollAcc: 0,
      holdTimer: setTimeout(() => {
        if (!tState || tState.moved || tState.multi) return;
        tState.holding = true;
        tpad.classList.add('holding');
        navigator.vibrate?.(12);
        ws.send({ type: 'mouse', op: 'down' });
      }, 350),
    };
  } else if (e.touches.length >= 2) {
    clearTimeout(tState?.holdTimer);
    if (tState?.holding) { ws.send({ type: 'mouse', op: 'up' }); tpad.classList.remove('holding'); }
    const avgY = (e.touches[0].clientY + e.touches[1].clientY) / 2;
    tState = { ...(tState ?? {}), multi: true, moved: true, holding: false, lastAvgY: avgY, scrollAcc: 0, holdTimer: 0 };
  }
}, { passive: false });

tpad.addEventListener('touchmove', e => {
  e.preventDefault();
  if (!tState) return;
  if (e.touches.length >= 2 || tState.multi) {
    if (e.touches.length >= 2) {
      const avgY = (e.touches[0].clientY + e.touches[1].clientY) / 2;
      tState.scrollAcc += avgY - (tState.lastAvgY ?? avgY);
      tState.lastAvgY = avgY;
      const steps = Math.trunc(tState.scrollAcc / 26);
      if (steps) { tState.scrollAcc -= steps * 26; queueScroll(steps); }
    }
    return;
  }
  const p = [...e.touches].find(x => x.identifier === tState.id) ?? e.touches[0];
  setSpot(p.clientX, p.clientY);
  const rawDx = p.clientX - tState.lastX, rawDy = p.clientY - tState.lastY;
  const now = performance.now(), dt = Math.max(8, now - tState.lastT);
  tState.lastX = p.clientX; tState.lastY = p.clientY; tState.lastT = now;
  if (!tState.moved && Math.hypot(p.clientX - tState.startX, p.clientY - tState.startY) >= 7) {
    tState.moved = true;
    clearTimeout(tState.holdTimer);
  }
  if (tState.moved || tState.holding) {
    const gain = Math.min(4.2, 1.35 + (Math.hypot(rawDx, rawDy) / dt) * 1.55);
    queueMove(rawDx * gain, rawDy * gain);
  }
}, { passive: false });

for (const ev of ['touchend', 'touchcancel']) {
  tpad.addEventListener(ev, e => {
    e.preventDefault();
    if (e.touches.length > 0) return;
    tpad.classList.remove('active', 'holding');
    if (!tState) return;
    const st = tState; tState = null;
    clearTimeout(st.holdTimer);
    if (rafId) { cancelAnimationFrame(rafId); flushMouse(); }
    if (ev === 'touchcancel') {
      if (st.holding) ws.send({ type: 'mouse', op: 'up' });
      return;
    }
    if (st.holding) ws.send({ type: 'mouse', op: 'up' });
    else if (!st.multi && !st.moved && performance.now() - st.startT < 350) ws.send({ type: 'mouse', op: 'click' });
  }, { passive: false });
}

// 电脑版鼠标在触控板内操作：移动指针、左键点击与拖拽、滚轮、右键返回
let lastMouse = null, mouseDown = null, wheelAcc = 0;
tpad.addEventListener('pointermove', e => {
  if (e.pointerType !== 'mouse') return;
  setSpot(e.clientX, e.clientY);
  tpad.classList.add('active');
  const dx = e.movementX || (lastMouse ? e.clientX - lastMouse.x : 0);
  const dy = e.movementY || (lastMouse ? e.clientY - lastMouse.y : 0);
  lastMouse = { x: e.clientX, y: e.clientY };
  if (mouseDown && !mouseDown.dragged && Math.hypot(e.clientX - mouseDown.x, e.clientY - mouseDown.y) >= 5) {
    mouseDown.dragged = true;
    tpad.classList.add('holding');
    ws.send({ type: 'mouse', op: 'down' });
  }
  if (dx || dy) queueMove(dx * 1.8, dy * 1.8);
});
tpad.addEventListener('pointerleave', e => {
  if (e.pointerType !== 'mouse') return;
  lastMouse = null;
  tpad.classList.remove('active', 'holding');
  if (mouseDown?.dragged) ws.send({ type: 'mouse', op: 'up' });
  mouseDown = null;
});
tpad.addEventListener('pointerdown', e => {
  if (e.pointerType !== 'mouse') return;
  e.preventDefault();
  lastMouse = { x: e.clientX, y: e.clientY };
  if (e.button === 2) { key('BACK'); return; }
  if (e.button === 0) mouseDown = { x: e.clientX, y: e.clientY, dragged: false };
});
tpad.addEventListener('pointerup', e => {
  if (e.pointerType !== 'mouse' || e.button !== 0 || !mouseDown) return;
  if (rafId) { cancelAnimationFrame(rafId); flushMouse(); }
  if (mouseDown.dragged) { tpad.classList.remove('holding'); ws.send({ type: 'mouse', op: 'up' }); }
  else ws.send({ type: 'mouse', op: 'click' });
  mouseDown = null;
});
tpad.addEventListener('wheel', e => {
  e.preventDefault();
  wheelAcc += e.deltaY;
  const steps = Math.trunc(wheelAcc / 40);
  if (steps) { wheelAcc -= steps * 40; queueScroll(-steps); }
}, { passive: false });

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
let shotBlob = null;
let shotFileName = '';
let lastShot = 0;
const isIOS = /iPad|iPhone|iPod/.test(navigator.userAgent) || (navigator.platform === 'MacIntel' && navigator.maxTouchPoints > 1);
const canShareImage = blob => {
  try {
    return !!blob && typeof navigator.share === 'function' && typeof navigator.canShare === 'function' &&
      navigator.canShare({ files: [new File([blob], 's.jpg', { type: 'image/jpeg' })] });
  } catch { return false; }
};
const blobToDataUrl = blob => new Promise((resolve, reject) => {
  const r = new FileReader();
  r.onload = () => resolve(r.result);
  r.onerror = reject;
  r.readAsDataURL(blob);
});
async function shoot() {
  // 连续截屏间隔不短于 1 秒，防止误连点
  if (Date.now() - lastShot < 1000) return;
  lastShot = Date.now();
  for (const s of [$('#bigshot'), $('#sheetShot')]) s.classList.add('busy');
  try {
    const r = await api('/api/screenshot');
    if (!r.ok) throw new Error(await r.text());
    const blob = await r.blob();
    if (shotUrl) URL.revokeObjectURL(shotUrl);
    shotBlob = blob;
    shotUrl = URL.createObjectURL(blob);
    // iOS Safari 长按 data:image/jpeg 图片才能可靠弹出“存储到照片”与转发菜单（blob: 常失败或只共享链接文本）
    const sheetSrc = isIOS ? await blobToDataUrl(blob) : shotUrl;
    const time = new Date().toLocaleTimeString(LANG, { hour12: false });
    shotFileName = `${t('shot_file')}-${time.replace(/:/g, '')}.jpg`;
    $('#bigshot').innerHTML = `<img src="${shotUrl}" alt="${t('tv_screen')}"><span class="tm num">${time}<span class="desk-only"> · ${t('tap_refresh')}</span></span>`;
    $('#sheetShot').innerHTML = `<img src="${sheetSrc}" alt="${t('tv_screen')}">`;
    $('#sheetTime').textContent = time;
    $('#save').href = shotUrl;
    $('#save').download = shotFileName;
    const shareOk = canShareImage(blob);
    $('#save').textContent = t(shareOk ? 'shot_share_save' : 'save');
    $('#shotSaveTip').hidden = !isIOS || shareOk;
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
$('#save').onclick = async e => {
  if (!shotBlob || !canShareImage(shotBlob)) return;
  e.preventDefault();
  try {
    await navigator.share({ files: [new File([shotBlob], shotFileName, { type: 'image/jpeg' })] });
  } catch (err) {
    if (err?.name !== 'AbortError') {
      // 分享接口异常时回退普通下载
      const a = document.createElement('a');
      a.href = shotUrl;
      a.download = shotFileName;
      a.click();
    }
  }
};
let pendingAppAction = null;
function syncMask() { $('#mask').hidden = $('#sheet').hidden && $('#confirmDlg').hidden; }
function sheet(open) { $('#sheet').hidden = !open; syncMask(); }
function closeConfirm() { pendingAppAction = null; $('#confirmDlg').hidden = true; syncMask(); }
// 手机版：看大图、存储
$('#viewShot').onclick = () => { if (shotUrl) sheet(true); else if (shotOk()) { sheet(true); shoot(); } };
$('#again').onclick = shoot;
$('#mask').onclick = () => { sheet(false); closeConfirm(); };
$('.grab').onclick = () => sheet(false);
$('#dlgCancel').onclick = closeConfirm;
$('#dlgOk').onclick = () => {
  const act = pendingAppAction;
  closeConfirm();
  if (act) appAction(act.pkg, act.action);
};
document.addEventListener('keydown', e => { if (e.key === 'Escape' && !$('#confirmDlg').hidden) closeConfirm(); });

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
const PINNED = 'bbcast-pinned';
let recent = JSON.parse(localStorage.getItem(RECENT) ?? '[]');
let pinned = JSON.parse(localStorage.getItem(PINNED) ?? '[]');
function togglePin(val) {
  if (pinned.includes(val)) {
    pinned = pinned.filter(x => x !== val);
    // 取消固定时退回最近发送顶部，防止手滑误删长文本
    recent = [val, ...recent.filter(x => x !== val)].slice(0, 5);
  } else {
    pinned = [val, ...pinned].slice(0, 20);
    recent = recent.filter(x => x !== val);
  }
  localStorage.setItem(RECENT, JSON.stringify(recent));
  localStorage.setItem(PINNED, JSON.stringify(pinned));
  renderRecent();
}
function textRow(val, isPinned) {
  const row = document.createElement('div');
  row.className = 'titem';
  const b = document.createElement('button');
  b.className = 'txt';
  b.textContent = val;
  b.onclick = () => { ta.value = val; sync(); };
  const star = document.createElement('button');
  star.className = 'pin' + (isPinned ? ' on' : '');
  star.setAttribute('aria-label', t(isPinned ? 'unpin_text' : 'pin_text'));
  star.title = t(isPinned ? 'unpin_text' : 'pin_text');
  star.innerHTML = '<svg class="ic"><use href="#i-star"/></svg>';
  star.onclick = () => togglePin(val);
  row.append(b, star);
  return row;
}
function renderRecent() {
  const pinnedSet = new Set(pinned);
  const shownRecent = recent.filter(x => !pinnedSet.has(x));
  $('#pinned').replaceChildren(...pinned.map(v => textRow(v, true)));
  $('#pinnedTitle').hidden = !pinned.length;
  $('#recent').replaceChildren(...shownRecent.map(v => textRow(v, false)));
  $('#recentTitle').hidden = !shownRecent.length;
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
  if (!pinned.includes(value)) {
    recent = [value, ...recent.filter(x => x !== value)].slice(0, 5);
    localStorage.setItem(RECENT, JSON.stringify(recent));
    renderRecent();
  }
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
$('#drop').onclick = () => fileInput.click();
fileInput.onchange = () => { addFiles([...fileInput.files]); fileInput.value = ''; };

const pushHint = $('#pushHint');
const rejected = []; // 本地拦截的文件（非 APK 或与电视架构不兼容），只在本页显示
const queue = []; // 已确认、等待上传：{ id, file }
const mine = new Set(); // 本页确认过的记录，可以取消
const progress = {}; // 记录 id → 本页上传进度
let current = null; // 正在上传：{ id, xhr }
let rejectSeq = 0;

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

// 兼容微信接收安装包时自动附加的数字后缀（如 foo.apk.1、foo.apks(1)），还原为真实扩展名
const pkgName = name => name.replace(/(\.(?:apk|apks|xapk|apkm))(?:\.\d+|\(\d+\))+$/i, '$1');
const isSingleApk = name => /\.apk$/i.test(name);
const isSplitPkg = name => /\.(?:apks|xapk|apkm)$/i.test(name);

const KNOWN_ABIS = ['arm64-v8a', 'armeabi-v7a', 'armeabi', 'x86_64', 'x86', 'mips64', 'mips', 'riscv64'];

// 只读 ZIP 末尾中央目录（几十 KB），毫秒级扫描条目名，不把整个大包读进内存；非标 ZIP 返回 null 放行
async function readZipEntryNames(file) {
  try {
    const tailLen = Math.min(file.size, 65557);
    if (tailLen < 22) return null;
    const tailStart = file.size - tailLen;
    const tail = new DataView(await file.slice(tailStart, file.size).arrayBuffer());
    let eocd = -1;
    for (let i = tailLen - 22; i >= 0; i--) {
      if (tail.getUint32(i, true) === 0x06054b50 && tail.getUint16(i + 20, true) === tailLen - i - 22) { eocd = i; break; }
    }
    if (eocd < 0) {
      for (let i = tailLen - 22; i >= 0; i--) {
        if (tail.getUint32(i, true) === 0x06054b50) { eocd = i; break; }
      }
    }
    if (eocd < 0) return null;
    let cdSize = tail.getUint32(eocd + 12, true);
    let cdOffset = tail.getUint32(eocd + 16, true);
    if ((cdSize === 0xffffffff || cdOffset === 0xffffffff) && eocd >= 20 && tail.getUint32(eocd - 20, true) === 0x07064b50) {
      const z64Off = Number(tail.getBigUint64(eocd - 12, true));
      if (z64Off >= 0 && z64Off + 56 <= file.size) {
        const z64 = new DataView(await file.slice(z64Off, z64Off + 56).arrayBuffer());
        if (z64.getUint32(0, true) === 0x06064b50) {
          cdSize = Number(z64.getBigUint64(40, true));
          cdOffset = Number(z64.getBigUint64(48, true));
        }
      }
    }
    if (cdOffset < 0 || cdSize <= 0 || cdOffset + cdSize > file.size || cdSize > 64 * 1048576) return null;
    const cdBuf = await file.slice(cdOffset, cdOffset + cdSize).arrayBuffer();
    const cd = new DataView(cdBuf);
    const bytes = new Uint8Array(cdBuf);
    const dec = new TextDecoder();
    const names = [];
    let pos = 0;
    while (pos + 46 <= cd.byteLength) {
      if (cd.getUint32(pos, true) !== 0x02014b50) break;
      const nameLen = cd.getUint16(pos + 28, true);
      const extraLen = cd.getUint16(pos + 30, true);
      const commentLen = cd.getUint16(pos + 32, true);
      const s = pos + 46;
      if (s + nameLen > cd.byteLength) break;
      names.push(dec.decode(bytes.subarray(s, s + nameLen)));
      pos = s + nameLen + extraLen + commentLen;
    }
    return names;
  } catch {
    return null;
  }
}

async function readApkAbis(file) {
  const names = await readZipEntryNames(file);
  if (!names) return null;
  const found = new Set();
  for (const name of names) {
    if (!name.startsWith('lib/') || !name.endsWith('.so')) continue;
    const slash = name.indexOf('/', 4);
    if (slash <= 4 || name.indexOf('/', slash + 1) >= 0) continue;
    const abi = name.slice(4, slash);
    if (KNOWN_ABIS.includes(abi)) found.add(abi);
  }
  return KNOWN_ABIS.filter(a => found.has(a));
}

// 分包（.apks/.xapk/.apkm）：仅当子 APK 文件名明确包含 ABI 标识时前置拦截，拿不准的放行交由电视端实测
const SPLIT_ABI_PATTERNS = [
  ['arm64-v8a', /(?:^|[._-])arm64[_-]v8a(?=[._-]|$)/i],
  ['armeabi-v7a', /(?:^|[._-])armeabi[_-]v7a(?=[._-]|$)/i],
  ['x86_64', /(?:^|[._-])x86[_-]64(?=[._-]|$)/i],
  ['x86', /(?:^|[._-])x86(?=[._-]|$)/i],
  ['riscv64', /(?:^|[._-])riscv64(?=[._-]|$)/i],
];
async function readSplitAbis(file) {
  const names = await readZipEntryNames(file);
  if (!names) return null;
  const found = new Set();
  for (const raw of names) {
    if (raw.startsWith('__MACOSX/') || !/\.apk$/i.test(raw)) continue;
    const stem = raw.slice(raw.lastIndexOf('/') + 1, -4);
    for (const [abi, re] of SPLIT_ABI_PATTERNS) {
      if (re.test(stem)) { found.add(abi); break; }
    }
  }
  return found.size ? KNOWN_ABIS.filter(a => found.has(a)) : null;
}

function checkApkAbi(apkAbis, tvAbis) {
  if (!apkAbis?.length || !tvAbis?.length || apkAbis.some(a => tvAbis.includes(a))) return null;
  const tv64 = tvAbis.includes('arm64-v8a'), tv32 = tvAbis.includes('armeabi-v7a') || tvAbis.includes('armeabi');
  const apk64 = apkAbis.includes('arm64-v8a'), apk32 = apkAbis.includes('armeabi-v7a') || apkAbis.includes('armeabi');
  if (!tv64 && tv32 && apk64 && !apk32) return { small: t('abi_64_on_32_small'), status: t('abi_64_on_32') };
  if (tv64 && !tv32 && apk32 && !apk64) return { small: t('abi_32_on_64_small'), status: t('abi_32_on_64') };
  return { small: t('abi_mismatch_small', apkAbis.join(' / '), tvAbis.join(' / ')), status: t('abi_mismatch', apkAbis.join('/')) };
}

async function addFiles(files) {
  pushHint.textContent = '';
  const batch = [];
  // 按当前电视最新推送记录的时间锚定本地拦截项顺序，既让刚被拦下的文件排在最上面，又不受手机与电视时钟偏差影响
  const baseTime = tv?.pushes?.[0]?.time ?? 0;
  for (const f of files) {
    const name = pkgName(f.name);
    if (f.size <= 0) {
      rejected.unshift({ name: f.name, size: '', small: t('empty_file_small', f.name), status: t('empty_file'), sortTime: baseTime + (++rejectSeq) * 1e-4 });
      continue;
    }
    if (isSingleApk(name) || isSplitPkg(name)) {
      const abis = isSingleApk(name) ? await readApkAbis(f) : await readSplitAbis(f);
      const mismatch = checkApkAbi(abis, tv?.abis);
      if (mismatch) {
        rejected.unshift({ name, size: mb(f.size), ...mismatch, sortTime: baseTime + (++rejectSeq) * 1e-4 });
        continue;
      }
    }
    batch.push({ file: f, name });
  }
  renderPushes();
  if (!batch.length) return;
  const r = await api('/api/push', { method: 'POST', body: JSON.stringify({ files: batch.map(a => ({ name: a.name, size: a.file.size })) }) });
  const body = await r.json();
  // 电视拒绝时记录里会写“电视已拒绝”；弹不出确认、空间不足等没有记录，在这里说明
  if (!r.ok) { pushHint.textContent = body.reason; return; }
  body.ids.forEach((id, i) => { mine.add(id); queue.push({ id, file: batch[i].file }); });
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

// 发送网页链接或 APK 下载链接到电视
const urlInput = $('#urlInput');
async function sendUrl() {
  const url = urlInput.value.trim();
  if (!url) return;
  pushHint.textContent = '';
  const btn = $('#urlSend');
  btn.disabled = true;
  try {
    const r = await api('/api/open-url', { method: 'POST', body: JSON.stringify({ url }) });
    const body = await r.json();
    pushHint.textContent = body.result || '';
    if (r.ok && body.ok) urlInput.value = '';
  } catch (e) {
    pushHint.textContent = e instanceof TypeError ? t('disconnected') : e.message;
  } finally {
    btn.disabled = false;
  }
}
$('#urlSend').onclick = sendUrl;
urlInput.addEventListener('keydown', e => { if (e.key === 'Enter' && !e.isComposing) { e.preventDefault(); sendUrl(); } });

// 已保存普通文件管理（Download/BBCast/）
let savedFiles = [];
let lastSavedPushSig = '';
function maybeReloadSaved() {
  const sig = (tv?.pushes ?? []).filter(p => p.status === 'SAVED').map(p => p.id).join(',');
  if (sig !== lastSavedPushSig) {
    lastSavedPushSig = sig;
    loadSavedFiles(true);
  }
}
async function loadSavedFiles(silent = false) {
  try {
    const r = await api('/api/files');
    if (!r.ok) return;
    savedFiles = await r.json();
    renderSavedFiles();
  } catch (e) {
    if (!silent) pushHint.textContent = e instanceof TypeError ? t('disconnected') : e.message;
  }
}
function renderSavedFiles() {
  $('#savedHead').hidden = !savedFiles.length;
  $('#savedFiles').replaceChildren(...savedFiles.map(f => {
    const el = document.createElement('div');
    el.className = 'srow';
    const mid = document.createElement('span');
    mid.style.minWidth = '0';
    const b = document.createElement('b');
    b.textContent = f.name;
    const sm = document.createElement('small');
    sm.textContent = `${mb(f.size)} · ${day(f.time)}`;
    mid.append(b, sm);
    const end = document.createElement('span');
    end.className = 'end';
    end.append(
      button(t('open'), 'obtn', async () => {
        const r = await api('/api/files/open', { method: 'POST', body: JSON.stringify({ id: f.id }) });
        pushHint.textContent = (await r.json()).result;
      }),
      button(t('delete_file'), 'obtn danger', async () => {
        const r = await api(`/api/files?id=${encodeURIComponent(f.id)}`, { method: 'DELETE' });
        pushHint.textContent = (await r.json()).result;
        loadSavedFiles(true);
      }),
    );
    el.append(mid, end);
    return el;
  }));
}
$('#refreshSaved').onclick = () => loadSavedFiles(false);

// 清除推送记录：电视上只清已结束的，本页被拒绝的非 APK 一起清掉
$('#clearPushes').onclick = () => {
  rejected.length = 0;
  api('/api/pushes/clear', { method: 'POST' });
  renderPushes();
};

function renderPushes() {
  const rows = rejected.map(r => ({ ...r, cls: 'bad', end: 'xc' }));
  for (const p of tv?.pushes ?? []) {
    const pct = progress[p.id];
    const uploading = pct !== undefined;
    const saved = p.status === 'SAVED';
    // 已安装（可打开）或普通文件已保存：绿色对勾
    const ok = (p.status === 'INSTALLED' && p.action === 'OPEN') || saved;
    const status = uploading ? t('uploading', pct) : saved ? p.note : ok ? day(p.time) : p.note;
    rows.push({
      ...p, sortTime: p.time, pct, status, size: mb(p.size),
      small: saved ? `${mb(p.size)} · ${p.note}` : ok ? `${mb(p.size)} · ${day(p.time)}` : status,
      cls: p.status === 'FAILED' ? 'bad' : ok ? 'ok' : '',
      end: p.status === 'FAILED' ? 'xc' : (saved || (p.status === 'INSTALLED' && p.action !== 'NONE')) ? 'checkc' : '',
      cancel: mine.has(p.id) && (p.status === 'QUEUED' || p.status === 'UPLOADING'),
    });
  }
  rows.sort((a, b) => b.sortTime - a.sortTime);
  $('#pushHead').hidden = !rejected.length && !(tv?.pushes ?? []).some(p => p.status === 'INSTALLED' || p.status === 'SAVED' || p.status === 'FAILED');
  $('#files').replaceChildren(...rows.map(r => {
    const el = document.createElement('div');
    el.className = 'row ' + r.cls;
    el.innerHTML = `<span class="ap2 c${color(r.name)}"></span><span style="min-width:0"><b></b>${r.pct !== undefined ? `<div class="pb"><i style="width:${r.pct}%"></i></div>` : ''}<small></small></span>
      <span class="size num"></span><span class="pct num"></span><span class="end">${r.end ? `<svg class="ic"><use href="#i-${r.end}"/></svg>` : ''}</span>`;
    el.querySelector('.ap2').textContent = [...r.name][0]?.toUpperCase() ?? '';
    el.querySelector('b').textContent = r.name;
    el.querySelector('small').textContent = r.small;
    el.querySelector('.size').textContent = r.size;
    const pctEl = el.querySelector('.pct');
    pctEl.textContent = r.status;
    if (r.small && r.small !== r.status) pctEl.title = r.small;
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

// ---------- 应用 ----------
let apps = [];
let appsSig = '';
let lastAppsGen = -1;
let appsLoaded = false;
let appsLoading = false;
let appFilter = 'user';
const FAV_APPS_KEY = 'bbcast-fav-apps';
let favAppPkgs = (() => { try { return JSON.parse(localStorage.getItem(FAV_APPS_KEY) || '[]'); } catch { return []; } })();
const appsHint = $('#appsHint');
const appSearch = $('#appSearch');

function saveFavApps() {
  localStorage.setItem(FAV_APPS_KEY, JSON.stringify(favAppPkgs));
  renderFavApps();
}

function toggleFavApp(pkg) {
  const i = favAppPkgs.indexOf(pkg);
  if (i >= 0) favAppPkgs.splice(i, 1);
  else favAppPkgs.unshift(pkg);
  saveFavApps();
  renderApps();
}

function renderFavApps() {
  const bar = $('#favApps');
  const items = favAppPkgs.map(pkg => apps.find(a => a.pkg === pkg)).filter(Boolean);
  bar.hidden = !items.length;
  if (!items.length) return;
  const tq = tokenQuery();
  bar.replaceChildren(...items.map(a => {
    const b = document.createElement('button');
    b.className = 'favchip';
    b.type = 'button';
    const img = document.createElement('img');
    img.src = `/api/apps/${encodeURIComponent(a.pkg)}/icon?${tq}`;
    img.alt = '';
    const sp = document.createElement('span');
    sp.textContent = a.name;
    b.append(img, sp);
    b.onclick = () => appAction(a.pkg, 'open');
    return b;
  }));
}

function openAppConfirm(app, action, titleKey, noteKey, okKey) {
  pendingAppAction = { pkg: app.pkg, action };
  $('#dlgTitle').textContent = t(titleKey, app.name);
  $('#dlgNote').textContent = t(noteKey, app.pkg);
  $('#dlgOk').textContent = t(okKey);
  $('#confirmDlg').hidden = false;
  syncMask();
}

function openUninstallConfirm(app) {
  openAppConfirm(app, 'uninstall', 'uninstall_dlg_title', 'uninstall_dlg_note', 'uninstall');
}

async function loadApps(silent = false) {
  if (appsLoading) return;
  appsLoading = true;
  if (!silent && !appsLoaded) $('#appsList').innerHTML = `<div class="empty">${t('apps_loading')}</div>`;
  try {
    const r = await api('/api/apps');
    if (!r.ok) throw new Error(await r.text());
    const next = await r.json();
    const sig = JSON.stringify(next);
    lastAppsGen = tv?.appsGen ?? lastAppsGen;
    const changed = sig !== appsSig || !appsLoaded;
    apps = next;
    appsSig = sig;
    appsLoaded = true;
    if (!silent) appsHint.textContent = '';
    if (changed) {
      renderApps();
      renderFavApps();
    }
  } catch (e) {
    if (!silent) appsHint.textContent = e instanceof TypeError ? t('disconnected') : e.message;
  } finally {
    appsLoading = false;
  }
}

function renderApps() {
  const q = appSearch.value.trim().toLowerCase();
  const filtered = apps.filter(a => (appFilter === 'all' || !a.system) &&
    (!q || a.name.toLowerCase().includes(q) || a.pkg.toLowerCase().includes(q)));
  if (!filtered.length) {
    const div = document.createElement('div');
    div.className = 'empty';
    div.textContent = t(q ? 'apps_no_match' : 'apps_empty');
    $('#appsList').replaceChildren(div);
    return;
  }
  const tq = tokenQuery();
  const adbReady = tv?.remote?.mode === 'ADB' && !tv.remote.error && !tv.remote.connecting;
  $('#appsList').replaceChildren(...filtered.map(a => {
    const row = document.createElement('div');
    row.className = 'approw';
    const img = document.createElement('img');
    img.className = 'apimg';
    img.loading = 'lazy';
    img.alt = '';
    img.src = `/api/apps/${encodeURIComponent(a.pkg)}/icon?${tq}`;
    const mid = document.createElement('span');
    mid.style.minWidth = '0';
    const b = document.createElement('b');
    b.textContent = a.name;
    const sm = document.createElement('small');
    const meta = [];
    if (a.version) meta.push('v' + a.version);
    if (a.size > 0) meta.push(mb(a.size));
    if (a.system) meta.push(t('apps_system_tag'));
    meta.push(a.pkg);
    sm.textContent = meta.join(' · ');
    mid.append(b, sm);
    const end = document.createElement('span');
    end.className = 'end';
    const star = document.createElement('button');
    star.type = 'button';
    const fav = favAppPkgs.includes(a.pkg);
    star.className = 'apstar' + (fav ? ' on' : '');
    star.title = t(fav ? 'unpin_app' : 'pin_app');
    star.setAttribute('aria-label', star.title);
    star.innerHTML = '<svg class="ic"><use href="#i-star"/></svg>';
    star.onclick = () => toggleFavApp(a.pkg);
    end.append(star, button(t('open'), 'obtn', () => appAction(a.pkg, 'open')));
    const exp = document.createElement('a');
    exp.className = 'obtn link';
    exp.href = `/api/apps/${encodeURIComponent(a.pkg)}/export?${tq}`;
    exp.textContent = t('export_apk');
    end.append(exp);
    for (const peer of tv?.peers ?? []) {
      end.append(button(t('send_to_peer', peer.name), 'obtn', () => sendAppToPeer(a.pkg, peer)));
    }
    if (adbReady && !a.self) {
      end.append(button(t('app_stop'), 'obtn', () => appAction(a.pkg, 'stop')));
      if (!a.system) end.append(button(t('app_clear_data'), 'obtn danger', () => openAppConfirm(a, 'clear', 'clear_dlg_title', 'clear_dlg_note', 'app_clear_data')));
    }
    if (!a.system && !a.self) end.append(button(t('uninstall'), 'obtn danger', () => openUninstallConfirm(a)));
    row.append(img, mid, end);
    return row;
  }));
}

async function sendAppToPeer(pkg, peer) {
  appsHint.textContent = t('sending_to_peer', peer.name);
  try {
    const r = await api(`/api/apps/${encodeURIComponent(pkg)}/send`, { method: 'POST', body: JSON.stringify({ peerUrl: peer.url }) });
    appsHint.textContent = (await r.json()).result;
  } catch (e) {
    appsHint.textContent = e instanceof TypeError ? t('disconnected') : e.message;
  }
}

async function appAction(pkg, action) {
  appsHint.textContent = '';
  try {
    const r = await api(`/api/apps/${encodeURIComponent(pkg)}/${action}`, { method: 'POST' });
    const body = await r.json();
    appsHint.textContent = body.result;
  } catch (e) {
    appsHint.textContent = e instanceof TypeError ? t('disconnected') : e.message;
  }
}

$$('[data-appfilter]').forEach(b => b.onclick = () => {
  appFilter = b.dataset.appfilter;
  for (const x of $$('[data-appfilter]')) x.setAttribute('aria-selected', String(x.dataset.appfilter === appFilter));
  renderApps();
});
appSearch.addEventListener('input', renderApps);
$('#appsRefresh').onclick = () => loadApps(false);

syncShotCol();
if (sharedUrlMatch) urlInput.value = sharedUrlMatch;
if (sharedText) ta.value = sharedText;
go(startPage ?? (isDesk() ? 'upload' : 'remote'));
