// 按浏览器语言截图网页：手机版（375 px 宽）和电脑版的上传、输入、遥控三页，并检查手机版没有横向滚动条。
// 截图存到 /tmp/bb-lang/web/。先 adb forward tcp:16688 tcp:6688，电视停在 BB Cast 主界面（截二维码换令牌）。
// 用法：node tools/lang-web.mjs [语言…]，默认 zh-CN zh-TW en ja ko fr
import { execSync } from 'node:child_process';
import { mkdirSync } from 'node:fs';
const { chromium } = await import('playwright');

const BASE = 'http://localhost:16688';
const OUT = '/tmp/bb-lang/web';
mkdirSync(OUT, { recursive: true });
const sh = cmd => execSync(cmd, { env: process.env }).toString().trim();
const langs = process.argv.length > 2 ? process.argv.slice(2) : ['zh-CN', 'zh-TW', 'en', 'ja', 'ko', 'fr'];

sh(`adb exec-out screencap -p > ${OUT}/tv-qr.png`);
const jar = sh(`find ${process.env.HOME}/.gradle/caches/modules-2 -name core-3.5.4.jar | head -1`);
const qr = new URL(sh(`java -cp ${jar} ${new URL('./QrDecode.java', import.meta.url).pathname} ${OUT}/tv-qr.png`));
const { token } = await (await fetch(`${BASE}/api/pair`, { method: 'POST', body: JSON.stringify({ key: qr.searchParams.get('k') || qr.hash.replace('#k=', '') }) })).json();

const browser = await chromium.launch();
let failed = 0;
for (const lang of langs) {
  for (const [kind, opts] of [['phone', { viewport: { width: 375, height: 812 }, hasTouch: true, isMobile: true }], ['desk', { viewport: { width: 1280, height: 800 } }]]) {
    const ctx = await browser.newContext({ ...opts, locale: lang });
    await ctx.addInitScript(t => localStorage.setItem('bbcast-token', t), token);
    const p = await ctx.newPage();
    for (const page of ['upload', 'input', 'remote', 'apps']) {
      // 只改 # 后面的部分浏览器不会重新加载，先到空白页
      await p.goto('about:blank');
      await p.goto(`${BASE}/#p=${page}`);
      await p.waitForSelector('#app:not([hidden])');
      await p.waitForTimeout(1500);
      await p.screenshot({ path: `${OUT}/${lang}-${kind}-${page}.png`, fullPage: true });
      if (kind === 'phone') {
        const wide = await p.evaluate(() => document.documentElement.scrollWidth > innerWidth);
        if (wide) { failed++; console.log(`✗ ${lang} 手机版 ${page} 页出现横向滚动条`); }
      }
      if (page === 'remote') {
        await p.click('[data-rmode=touch]');
        await p.waitForTimeout(300);
        await p.screenshot({ path: `${OUT}/${lang}-${kind}-remote-touch.png`, fullPage: true });
        if (kind === 'phone') {
          const wide = await p.evaluate(() => document.documentElement.scrollWidth > innerWidth);
          if (wide) { failed++; console.log(`✗ ${lang} 手机版 remote-touch 页出现横向滚动条`); }
        }
      }
    }
    await ctx.close();
  }
  console.log(`${lang} → ${OUT}/${lang}-*.png`);
}
await browser.close();
console.log(failed ? `${failed} 项失败` : '手机版都没有横向滚动条');
process.exit(failed ? 1 : 0);
