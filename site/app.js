(() => {
  const REPO = 'imbbbbb/bb-cast';
  const T = window.BB_T || {};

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
      const r = await fetch(`https://api.github.com/repos/${REPO}`);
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

  // 8. Live GitHub Release metadata
  async function loadRelease() {
    const dlBtns = document.querySelectorAll('[data-dl-apk]');
    const verEl = document.getElementById('relVer');
    const metaEl = document.getElementById('relMeta');
    const shaRow = document.getElementById('shaRow');
    const shaVal = document.getElementById('shaVal');
    const cacheKey = 'bbcast-rel-v1';

    let data = null;
    try {
      const cached = JSON.parse(localStorage.getItem(cacheKey) || 'null');
      if (cached && Date.now() - cached.t < 600e3) data = cached.d;
    } catch {}

    if (!data) {
      try {
        const r = await fetch(`https://api.github.com/repos/${REPO}/releases/latest`);
        if (r.ok) {
          const j = await r.json();
          const apk = (j.assets || []).find(a => /\.apk$/i.test(a.name));
          if (apk) {
            const digest = typeof apk.digest === 'string' && apk.digest.startsWith('sha256:')
              ? apk.digest.slice(7)
              : '';
            data = {
              ver: j.tag_name || 'v1.0.0',
              name: apk.name,
              url: apk.browser_download_url,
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
