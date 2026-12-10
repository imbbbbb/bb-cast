(() => {
  const REPO = 'imbbbbb/bb-cast';
  const T = window.BB_T || {};
  const scriptEl = document.currentScript;
  const SITE_ROOT = scriptEl ? new URL('.', scriptEl.src).href : location.href;

  function fetchTimeout(url, opts = {}, ms = 5000) {
    const ctrl = new AbortController();
    const timer = setTimeout(() => ctrl.abort(), ms);
    return fetch(url, { ...opts, signal: ctrl.signal }).finally(() => clearTimeout(timer));
  }

  // 1. Scroll reveal
  const io = 'IntersectionObserver' in window
    ? new IntersectionObserver(entries => {
        for (const e of entries) {
          if (e.isIntersecting) {
            e.target.classList.add('in');
            io.unobserve(e.target);
          }
        }
      }, { rootMargin: '0px 0px -8% 0px' })
    : null;
  document.querySelectorAll('.reveal').forEach(el => io ? io.observe(el) : el.classList.add('in'));

  // 2. Hero TV + Phone synchronized scene switcher
  const sceneBtns = [...document.querySelectorAll('[data-scene]')];
  const tvImgs = [...document.querySelectorAll('.tv-screen img[data-for]')];
  const phoneImgs = [...document.querySelectorAll('.phone-screen img[data-for]')];
  const caption = document.getElementById('sceneCaption');
  let autoTimer = null;

  function setScene(name) {
    sceneBtns.forEach(b => b.classList.toggle('active', b.dataset.scene === name));
    tvImgs.forEach(img => img.classList.toggle('active', img.dataset.for === name));
    phoneImgs.forEach(img => img.classList.toggle('active', img.dataset.for === name));
    if (caption && T.scenes && T.scenes[name]) caption.textContent = T.scenes[name];
  }

  if (sceneBtns.length) {
    const order = sceneBtns.map(b => b.dataset.scene);
    let idx = 0;
    sceneBtns.forEach((btn, i) => {
      btn.addEventListener('click', () => {
        if (autoTimer) { clearInterval(autoTimer); autoTimer = null; }
        idx = i;
        setScene(btn.dataset.scene);
      });
    });
    if (!matchMedia('(prefers-reduced-motion: reduce)').matches) {
      autoTimer = setInterval(() => {
        idx = (idx + 1) % order.length;
        setScene(order[idx]);
      }, 4600);
    }
  }

  // 3. Generic scoped tab switchers
  document.querySelectorAll('[data-tabs]').forEach(bar => {
    const group = bar.dataset.tabs;
    const buttons = [...bar.querySelectorAll('[data-tab]')];
    const panes = [...document.querySelectorAll(`[data-pane-group="${group}"]`)];
    buttons.forEach(btn => {
      btn.addEventListener('click', () => {
        const target = btn.dataset.tab;
        buttons.forEach(b => b.classList.toggle('active', b === btn));
        panes.forEach(p => p.classList.toggle('active', p.dataset.pane === target));
      });
    });
  });

  // 4. Deep-link into <details> FAQ items (e.g. #faq-play-protect, #faq-cant-open)
  function openHashDetails() {
    if (!location.hash) return;
    const el = document.getElementById(location.hash.slice(1));
    if (el && el.tagName === 'DETAILS') el.open = true;
  }
  document.querySelectorAll('a[href^="#faq-"]').forEach(a => {
    a.addEventListener('click', () => {
      const el = document.getElementById(a.getAttribute('href').slice(1));
      if (el && el.tagName === 'DETAILS') el.open = true;
    });
  });
  window.addEventListener('hashchange', openHashDetails);
  openHashDetails();

  // 5. Language preference persistence
  document.querySelectorAll('[data-set-lang]').forEach(a => {
    a.addEventListener('click', () => {
      try { localStorage.setItem('bbcast-site-lang', a.dataset.setLang); } catch {}
    });
  });

  // 6. Copy buttons (SHA-256 etc.)
  document.querySelectorAll('[data-copy]').forEach(btn => {
    btn.addEventListener('click', async () => {
      const target = document.getElementById(btn.dataset.copy);
      const val = target ? (target.dataset.raw || target.textContent.trim()) : '';
      if (!val) return;
      try {
        await navigator.clipboard.writeText(val);
      } catch {
        const ta = document.createElement('textarea');
        ta.value = val;
        document.body.appendChild(ta);
        ta.select();
        document.execCommand('copy');
        ta.remove();
      }
      const old = btn.textContent;
      btn.textContent = T.copied || 'Copied';
      setTimeout(() => { btn.textContent = old; }, 1600);
    });
  });

  // 7. Live GitHub Stars (cached 1h in localStorage)
  const starEl = document.getElementById('ghStars');
  async function loadStars() {
    if (!starEl) return;
    const cacheKey = 'bbcast-stars-v1';
    try {
      const cached = JSON.parse(localStorage.getItem(cacheKey) || 'null');
      if (cached && Date.now() - cached.t < 3600e3) {
        if (cached.n > 0) starEl.textContent = `★ ${formatStars(cached.n)}`;
        return;
      }
      const r = await fetchTimeout(`https://api.github.com/repos/${REPO}`, {}, 4000);
      if (!r.ok) return;
      const j = await r.json();
      const n = Number(j.stargazers_count || 0);
      localStorage.setItem(cacheKey, JSON.stringify({ n, t: Date.now() }));
      if (n > 0) starEl.textContent = `★ ${formatStars(n)}`;
    } catch {}
  }
  function formatStars(n) {
    return n >= 1000 ? (n / 1000).toFixed(1).replace(/\.0$/, '') + 'k' : String(n);
  }
  loadStars();

  // 8. Release metadata: prefer same-origin dl/latest.json (works without api.github.com), fallback to GitHub API
  async function loadRelease() {
    const dlBtns = document.querySelectorAll('[data-dl-apk]');
    const ghLinks = document.querySelectorAll('[data-dl-gh]');
    const verEl = document.getElementById('relVer');
    const metaEl = document.getElementById('relMeta');
    const shaRow = document.getElementById('shaRow');
    const shaVal = document.getElementById('shaVal');
    const manifestUrl = new URL('dl/latest.json', SITE_ROOT).href;
    const cacheKey = 'bbcast-rel-v3';

    let data = null;
    try {
      const r = await fetchTimeout(manifestUrl, { cache: 'no-cache' }, 5000);
      if (r.ok) {
        const j = await r.json();
        if (j && j.versionName && j.url) {
          const ver = 'v' + String(j.versionName).replace(/^v/i, '');
          const apkUrl = new URL(j.url, manifestUrl).href;
          data = {
            ver,
            name: apkUrl.split('/').pop() || `bb-cast-${j.versionName}.apk`,
            url: apkUrl,
            ghUrl: `https://github.com/${REPO}/releases/tag/${ver}`,
            size: Number(j.size || 0),
            sha256: String(j.sha256 || '').toLowerCase(),
          };
          try { localStorage.setItem(cacheKey, JSON.stringify({ d: data, t: Date.now() })); } catch {}
        }
      }
    } catch {}

    if (!data) {
      try {
        const cached = JSON.parse(localStorage.getItem(cacheKey) || 'null');
        if (cached && Date.now() - cached.t < 600e3) data = cached.d;
      } catch {}
    }

    if (!data) {
      try {
        const r = await fetchTimeout(`https://api.github.com/repos/${REPO}/releases/latest`, {}, 5000);
        if (r.ok) {
          const j = await r.json();
          const apk = (j.assets || []).find(a => /\.apk$/i.test(a.name));
          if (apk) {
            const digest = typeof apk.digest === 'string' && apk.digest.startsWith('sha256:')
              ? apk.digest.slice(7)
              : '';
            const ver = j.tag_name || 'v1.1.3';
            data = {
              ver,
              name: apk.name,
              url: apk.browser_download_url,
              ghUrl: `https://github.com/${REPO}/releases/tag/${ver}`,
              size: apk.size,
              sha256: digest,
            };
            try { localStorage.setItem(cacheKey, JSON.stringify({ d: data, t: Date.now() })); } catch {}
          }
        }
      } catch {}
    }

    if (!data) return;
    dlBtns.forEach(a => { a.href = data.url; });
    if (data.ghUrl) ghLinks.forEach(a => { a.href = data.ghUrl; });
    const heroVer = document.getElementById('heroDlVer');
    if (heroVer) heroVer.textContent = ` · ${data.ver}`;
    if (verEl) verEl.textContent = data.ver;
    if (metaEl && data.size) {
      const mb = (data.size / 1048576).toFixed(1) + ' MB';
      metaEl.textContent = `${data.name} · ${mb} · Android 9+ (arm64-v8a / armeabi-v7a)`;
    }
    if (data.sha256 && shaRow && shaVal) {
      shaVal.dataset.raw = data.sha256;
      shaVal.textContent = `SHA-256: ${data.sha256}`;
      shaRow.hidden = false;
    }
  }
  loadRelease();
})();
