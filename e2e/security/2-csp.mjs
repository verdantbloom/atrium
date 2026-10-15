// security: the Content Security Policy and the other response headers (scripts/security-headers.env, which
// backend.sh sets). The app runs with them enforced (lazy KaTeX, highlight.js and CodeMirror chunks, fonts, the
// socket), injected scripts and eval are refused, and no other site can frame it.
//
// The policy allows WebAssembly and blob: workers (the Python sandbox's worker), never eval and never inline scripts.
//
//   node e2e/security/2-csp.mjs http://127.0.0.1:22610
import fs from 'node:fs';
import { finish, launch, seeder, signIn, sleep, waitFor } from '../lib.mjs';
import { importChat } from '../chat-thread/lib/thread.mjs';
import { armTraps, assertClean } from './lib/sec.mjs';

const BASE = process.argv[2];
const s = await launch(BASE, { tag: 'security-csp' });
const { page } = s;

const META_CSP = (() => {
  const html = fs.readFileSync(new URL('../../src/jsMain/resources/index.html', import.meta.url), 'utf8');
  return /http-equiv="Content-Security-Policy" content="([^"]+)"/.exec(html)[1];
})();

const directives = (csp) => Object.fromEntries(csp.split(';').map((d) => d.trim().split(/\s+/)).filter((d) => d[0]).map(([k, ...v]) => [k, v.join(' ')]));

let err;
try {
  await s.step('every response carries the security headers', async () => {
    const index = await (await fetch(BASE + '/')).text();
    const entry = /<script src="(\/atrium-[0-9a-f]{8}\.js)"><\/script>/.exec(index)?.[1];
    if (!entry) throw new Error('no hashed entry script in index.html');
    for (const p of ['/', '/c/some-chat', entry, '/api/v1/instance']) {
      const r = await fetch(BASE + p);
      const h = (n) => r.headers.get(n) || '';
      if (h('x-frame-options') !== 'DENY') throw new Error(`${p}: X-Frame-Options ${h('x-frame-options')}`);
      if (h('x-content-type-options') !== 'nosniff') throw new Error(`${p}: nosniff missing`);
      if (h('referrer-policy') !== 'strict-origin-when-cross-origin') throw new Error(`${p}: Referrer-Policy ${h('referrer-policy')}`);
      if (!h('content-type').includes('html')) continue;
      const csp = directives(h('content-security-policy'));
      if (csp['frame-ancestors'] !== "'none'") throw new Error(`${p}: frame-ancestors ${csp['frame-ancestors']}`);
      if (csp['script-src'] !== "'self' 'wasm-unsafe-eval'" || csp['object-src'] !== "'none'" || csp['base-uri'] !== "'none'") throw new Error(`${p}: CSP ${h('content-security-policy')}`);
      if (csp['worker-src'] !== "'self' blob:") throw new Error(`${p}: worker-src ${csp['worker-src']}`);
      if (h('cross-origin-opener-policy') !== 'same-origin') throw new Error(`${p}: COOP ${h('cross-origin-opener-policy')}`);
    }
    // Cache-busting names: the entry is cached for a year, index.html is revalidated on every load.
    if (!/immutable/.test((await fetch(BASE + entry)).headers.get('cache-control') || '')) throw new Error('the entry script is not cached as immutable');
    if (!/no-cache/.test((await fetch(BASE + '/')).headers.get('cache-control') || '')) throw new Error('index.html is cached');
    // The page's own <meta> policy is the header's, minus frame-ancestors (a <meta> policy can't carry it).
    const header = directives((await fetch(BASE + '/')).headers.get('content-security-policy'));
    delete header['frame-ancestors'];
    const meta = directives(META_CSP);
    if (JSON.stringify(meta) !== JSON.stringify(header)) throw new Error(`meta CSP ${JSON.stringify(meta)} != header ${JSON.stringify(header)}`);
    if (/<script(?![^>]*\bsrc=)[^>]*>/i.test(index) || /\son[a-z]+=/i.test(index)) throw new Error('index.html has an inline script or handler');
  });

  await s.step('the app works under the policy: math, code, the notes editor, fonts, the socket', async () => {
    const seed = await seeder(BASE);
    const md = 'Math $E = mc^2$ and code:\n\n```python\nprint("hi")\n```\n';
    const chat = await importChat(seed, undefined, { title: 'CSP check', turns: [['show me', md]] });
    const note = (await seed.note({ title: 'CSP note', content: '# Title\n\nBody' })).id;
    await armTraps(page);
    await signIn(s);
    await s.goto(`/c/${chat}`, { waitFor: '.message-render-md .katex' });
    await page.waitForSelector('.message-render-md .hljs-built_in, .message-render-md .hljs-string', { timeout: 20000 });
    // KaTeX's stylesheet and fonts loaded (its CSS is injected as a <style> element by the bundle).
    await waitFor(() => page.evaluate(() => getComputedStyle(document.querySelector('.katex')).fontFamily.includes('KaTeX')), { what: 'KaTeX CSS' });
    await s.goto(`/notes/${note}`, { waitFor: '.cm-editor .cm-content' });
    await waitFor(() => page.evaluate(() => document.fonts.check('14px "JetBrains Mono"')), { what: 'JetBrains Mono' });
    // The socket is connected under connect-src 'self'.
    await waitFor(() => page.$eval('[data-testid="socket-status"]', (e) => e.dataset.state === 'ok').catch(() => false), { what: 'socket connected' });
    // The dev kit loads every bundled library (markdown-it, DOMPurify, highlight.js, KaTeX, Yjs, CodeMirror).
    await s.goto('/dev/kit', { waitFor: '[data-testid="library-smoke"]' });
    await waitFor(
      () => page.$$eval('[data-testid="library-smoke"] [data-ok]', (els) => els.length >= 5 && els.every((e) => e.dataset.ok === 'true')),
      { timeout: 20000, what: 'every library loads' },
    );
    await s.idle();
    await assertClean(s, 'app under CSP');
  });

  await s.step('injected scripts, inline handlers and eval are refused', async () => {
    // A separate, signed-out browser context: the refusals log console errors there, which is the point.
    const ctx = await s.browser.createBrowserContext();
    const probe = await ctx.newPage();
    await probe.goto(`${BASE}/auth`, { waitUntil: 'domcontentloaded' });
    await probe.waitForSelector('#email');
    const r = await probe.evaluate(async () => {
      const violations = [];
      document.addEventListener('securitypolicyviolation', (e) => violations.push(e.violatedDirective));
      window.__ran = [];
      const script = document.createElement('script');
      script.textContent = "window.__ran.push('inline')";
      document.body.appendChild(script);
      const img = document.createElement('img');
      img.setAttribute('onerror', "window.__ran.push('handler')");
      img.src = 'data:,x';
      document.body.appendChild(img);
      // blob: is allowed for workers (the Python sandbox), not for scripts on the page.
      const blob = document.createElement('script');
      blob.src = URL.createObjectURL(new Blob(["window.__ran.push('blob')"], { type: 'text/javascript' }));
      document.body.appendChild(blob);
      const remote = document.createElement('script');
      remote.src = 'https://exfil.atrium.test/x.js';
      document.body.appendChild(remote);
      const frame = document.createElement('a');
      frame.href = 'javascript:window.__ran.push("js-url")';
      document.body.appendChild(frame);
      frame.click();
      await new Promise((res) => setTimeout(res, 600));
      return { ran: window.__ran, violations };
    });
    // DevTools' own evaluations are exempt from the eval rule unless asked not to be.
    const cdp = await probe.createCDPSession();
    const evalProbe = async (expr) =>
      (await cdp.send('Runtime.evaluate', { expression: `(() => { try { ${expr}; return 'ran'; } catch (e) { return e.name; } })()`, allowUnsafeEvalBlockedByCSP: false, returnByValue: true })).result.value;
    r.evalError = await evalProbe(`eval("window.__ran.push('eval')")`);
    r.fnError = await evalProbe(`new Function("window.__ran.push('function')")()`);
    r.timerString = await evalProbe(`setTimeout("window.__ran.push('timer')", 0)`);
    await sleep(200);
    r.ran = await probe.evaluate(() => window.__ran);
    await ctx.close();
    if (r.ran.length) throw new Error(`ran under the policy: ${r.ran.join(', ')}`);
    if (r.evalError !== 'EvalError' || r.fnError !== 'EvalError') throw new Error(`eval allowed: ${JSON.stringify(r)}`);
    if (r.timerString === 'ran' && r.ran.includes('timer')) throw new Error('a string timer ran');
    for (const d of ['script-src-elem', 'script-src-attr']) {
      if (!r.violations.includes(d)) throw new Error(`no ${d} violation reported: ${r.violations.join(', ')}`);
    }
  });

  await s.step('another site cannot frame Atrium (clickjacking)', async () => {
    const ctx = await s.browser.createBrowserContext();
    const evil = await ctx.newPage();
    await evil.setContent(`<h1>Win a prize</h1><iframe id="f" src="${BASE}/auth" width="800" height="600"></iframe>`);
    await sleep(2500);
    let framed = false;
    for (const f of evil.frames()) {
      if (f === evil.mainFrame()) continue;
      framed ||= await f.evaluate(() => !!document.querySelector('#email, [data-testid="auth-card"]')).catch(() => false);
    }
    await ctx.close();
    if (framed) throw new Error('the sign-in page rendered inside another site');
  });
} catch (e) {
  err = e;
}
await finish(s, err);
