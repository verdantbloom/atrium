// Atrium e2e plumbing: headless Chrome (puppeteer-core + the system Chrome) against the real Kotlin backend.
//
// Every test records "problems": console errors, page errors, failed requests, HTTP >= 400 (unless the test
// declares it expected with s.expectHttp), and chat error events on the socket. A run passes only with none.
//
//   import { launch, signIn, shots, axe, noSidewaysScroll, finish } from '../lib.mjs';
//   const s = await launch(process.argv[2], { tag: 'notes', out: 'reports/atrium-notes' });
//   await s.step('sign in', () => signIn(s));
//   ...
//   await finish(s);   // prints a summary, exits non-zero on failures or problems
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { createRequire } from 'node:module';
import puppeteer from 'puppeteer-core';

const require = createRequire(import.meta.url);
export const CHROME = process.env.CHROME || process.env.CHROME_BIN || '/usr/bin/google-chrome';
export const ADMIN = {
  email: process.env.ATRIUM_ADMIN_EMAIL || 'admin@atrium.test',
  password: process.env.ATRIUM_ADMIN_PASSWORD || 'atrium-admin',
  name: process.env.ATRIUM_ADMIN_NAME || 'Admin',
};
export const DESKTOP = { width: 1440, height: 900 };
export const PHONE = { width: 390, height: 844, isMobile: true, hasTouch: true, deviceScaleFactor: 2 };
export const TABLET = { width: 768, height: 1024 };
/** Screenshot sizes for `shots(..., { sizes })`: the default pair, and the three the integration journeys use. */
export const SIZES_2 = [['1440', DESKTOP], ['390', PHONE]];
export const SIZES_3 = [['1440', DESKTOP], ['768', TABLET], ['390', PHONE]];

export const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

/** Poll `pred` (sync or async) until truthy; returns its value. */
export async function waitFor(pred, { timeout = 15000, interval = 100, what = 'condition' } = {}) {
  const t0 = Date.now();
  for (;;) {
    const v = await pred();
    if (v) return v;
    if (Date.now() - t0 > timeout) throw new Error(`timeout waiting for ${what}`);
    await sleep(interval);
  }
}

/**
 * Launch Chrome on `base` (e.g. http://127.0.0.1:21200).
 * opts.out: directory for screenshots (FAIL-*.png on step failures); opts.tag: log prefix.
 */
export async function launch(base, { tag = 'e2e', out = null, viewport = DESKTOP } = {}) {
  if (!base) throw new Error('usage: node <test>.mjs <base-url>');
  const BASE = base.replace(/\/$/, '');
  const origin = new URL(BASE).origin;
  const problems = [];
  const steps = [];
  const expected = [];
  const inflight = new Map();
  let current = 'start';
  let navigating = 0;
  const problem = (what) => {
    problems.push({ step: current, what });
    console.error(`[${tag}] PROBLEM in "${current}": ${what}`);
  };

  const profile = fs.mkdtempSync(path.join(os.tmpdir(), 'atrium-e2e-'));
  const browser = await puppeteer.launch({
    executablePath: CHROME,
    headless: true,
    userDataDir: profile,
    args: ['--no-sandbox', '--disable-gpu', '--lang=en-US', '--font-render-hinting=none', '--hide-scrollbars'],
    defaultViewport: viewport,
  });
  const page = await browser.newPage();
  page.setDefaultTimeout(15000);
  const cdp = await page.createCDPSession();
  await cdp.send('Network.enable');
  const mainFrame = (await cdp.send('Page.getFrameTree')).frameTree.frame.id;

  cdp.on('Network.requestWillBeSent', (e) => {
    // A new document in the tab: requests of the old one that the navigation cut off may never report an end (no
    // loadingFinished/loadingFailed), so `idle` stops waiting for them (they are still checked if they do end).
    if (e.type === 'Document' && e.frameId === mainFrame) {
      for (const r of inflight.values()) if (r.loaderId !== e.loaderId) r.orphan = true;
    }
    if (!e.request.url.startsWith(origin)) return;
    inflight.set(e.requestId, { method: e.request.method, url: e.request.url, path: new URL(e.request.url).pathname, type: e.type, loaderId: e.loaderId });
  });
  cdp.on('Network.responseReceived', (e) => {
    const r = inflight.get(e.requestId);
    if (!r) return;
    r.status = e.response.status;
    if (r.status >= 400) {
      const ok = expected.find((x) => x.status === r.status && x.path.test(r.path) && (!x.method || x.method === r.method));
      if (ok) ok.seen++;
      else r.unexpected = true;
    }
  });
  cdp.on('Network.loadingFinished', async (e) => {
    const r = inflight.get(e.requestId);
    inflight.delete(e.requestId);
    if (!r?.unexpected) return;
    let body = '';
    try {
      body = (await cdp.send('Network.getResponseBody', { requestId: e.requestId })).body.slice(0, 400);
    } catch {}
    problem(`HTTP ${r.status} ${r.method} ${r.path} ${body}`);
  });
  cdp.on('Network.loadingFailed', (e) => {
    const r = inflight.get(e.requestId);
    inflight.delete(e.requestId);
    if (!r) return;
    if (e.canceled || e.errorText === 'net::ERR_ABORTED') {
      if (navigating > 0 || r.path.startsWith('/ws/')) return;
    }
    problem(`request failed (${e.errorText}): ${r.method} ${r.path}`);
  });
  cdp.on('Network.webSocketFrameReceived', (e) => {
    const data = e.response.payloadData;
    if (data.startsWith('42') && data.includes('"chat:message:error"')) problem(`chat:message:error ${data.slice(0, 300)}`);
    if (data.startsWith('44')) problem(`socket.io connect_error ${data.slice(0, 200)}`);
  });
  page.on('console', (m) => {
    if (m.type() !== 'error') return;
    // Chrome logs every HTTP error response as "Failed to load resource"; expected ones are not problems.
    const failed = /^Failed to load resource: the server responded with a status of (\d+)/.exec(m.text());
    if (failed && m.location()?.url) {
      const u = new URL(m.location().url);
      const status = Number(failed[1]);
      if (u.origin === origin && expected.some((x) => x.status === status && x.path.test(u.pathname))) return;
    }
    problem(`console error: ${m.text()}`);
  });
  page.on('pageerror', (err) => problem(`page error: ${err.message || err}`));

  const s = {
    BASE,
    page,
    browser,
    problems,
    steps,
    out,
    tag,
    /** Declare an HTTP error the test causes on purpose (e.g. 400 on a wrong password). */
    expectHttp(status, pathRe, method) {
      expected.push({ status, path: pathRe, method, seen: 0 });
    },
    /** Navigate within the app by URL (a full page load). */
    async goto(p, { waitFor: sel } = {}) {
      navigating++;
      try {
        await page.goto(BASE + p, { waitUntil: 'domcontentloaded' });
        if (sel) await page.waitForSelector(sel, { visible: true });
      } finally {
        await sleep(200);
        navigating--;
      }
    },
    /** Something we do causes a navigation or reload (requests it cancels are not failures). */
    async navigating(fn) {
      navigating++;
      try {
        return await fn();
      } finally {
        await sleep(300);
        navigating--;
      }
    },
    /** Wait until no same-origin HTTP request (other than socket.io) has been in flight for `quiet` ms. */
    async idle(quiet = 500, timeout = 15000) {
      const t0 = Date.now();
      let since = Date.now();
      while (Date.now() - t0 < timeout) {
        const busy = [...inflight.values()].some((r) => !r.orphan && !r.path.startsWith('/ws/'));
        if (busy) since = Date.now();
        else if (Date.now() - since >= quiet) return;
        await sleep(50);
      }
      const open = [...inflight.values()].filter((r) => !r.orphan && !r.path.startsWith('/ws/')).map((r) => `${r.method} ${r.path}`);
      console.error(`[${tag}] idle: still waiting after ${timeout} ms on ${open.join(', ') || 'nothing'}`);
    },
    /** Run a named step; on failure saves FAIL-<step>.png in `out` and rethrows. */
    async step(name, fn) {
      current = name;
      const t0 = Date.now();
      console.error(`[${tag}] ${name}`);
      try {
        const v = await fn();
        steps.push({ step: name, ok: true, ms: Date.now() - t0 });
        return v;
      } catch (err) {
        steps.push({ step: name, ok: false, error: String(err.stack || err) });
        if (out) {
          fs.mkdirSync(out, { recursive: true });
          await page.screenshot({ path: path.join(out, `FAIL-${name.replace(/[^a-z0-9]+/gi, '-')}.png`) }).catch(() => {});
        }
        throw err;
      }
    },
    async close() {
      await browser.close().catch(() => {});
      fs.rmSync(profile, { recursive: true, force: true });
    },
  };
  return s;
}

/** Text content of the first element matching `sel` (or null). */
export const text = (s, sel) => s.page.$eval(sel, (el) => el.textContent.trim()).catch(() => null);

/** Click the first visible element matching `sel` whose text matches `re`. */
export async function clickText(s, sel, re, timeout = 10000) {
  const handle = await waitFor(
    async () => {
      for (const h of await s.page.$$(sel)) {
        const ok = await h.evaluate((el, src, flags) => {
          const vis = !!(el.offsetWidth || el.offsetHeight || el.getClientRects().length);
          return vis && new RegExp(src, flags).test((el.innerText || el.textContent || '').trim());
        }, re.source, re.flags);
        if (ok) return h;
      }
      return null;
    },
    { timeout, what: `${sel} with text ${re}` },
  );
  await handle.click();
}

/**
 * Wait until `sel` is visible and has stopped moving (a drawer, sheet or popover that slides in): clicking or
 * photographing it mid-animation misses or blurs.
 */
export async function waitStill(s, sel, { timeout = 10000 } = {}) {
  await s.page.waitForSelector(sel, { visible: true, timeout });
  let last = null;
  await waitFor(
    async () => {
      const box = await s.page.$eval(sel, (e) => {
        const r = e.getBoundingClientRect();
        return [r.x, r.y, r.width, r.height].map(Math.round).join(',');
      });
      const still = box === last;
      last = box;
      return still;
    },
    { timeout, interval: 120, what: `${sel} to stop moving` },
  );
}

/**
 * Click `sel`, finding it again if the page re-renders it under the pointer (a detached or not yet clickable node);
 * any other error, or still failing after `timeout`, is thrown.
 */
export async function clickRetry(s, sel, { timeout = 10000 } = {}) {
  const t0 = Date.now();
  for (;;) {
    try {
      await s.page.waitForSelector(sel, { visible: true, timeout });
      await s.page.click(sel);
      return;
    } catch (err) {
      if (Date.now() - t0 > timeout || !/detached|not clickable/i.test(String(err))) throw err;
      await sleep(100);
    }
  }
}

/** Current path of the page (`/c/123`). */
export const pathOf = (s) => new URL(s.page.url()).pathname;

/** Wait until the page's path matches `re`. */
export const waitPath = (s, re, timeout = 15000) => waitFor(() => re.test(pathOf(s)), { timeout, what: `path ${re}` });

/** Sign in through the /auth screen and wait for the shell. */
export async function signIn(s, user = ADMIN) {
  await s.goto('/auth', { waitFor: '#email' });
  await s.page.type('#email', user.email);
  await s.page.type('#password', user.password);
  await s.navigating(async () => {
    await s.page.click('[data-testid="auth-submit"]');
    await s.page.waitForSelector('[data-testid="sidebar"]', { visible: true, timeout: 20000 });
  });
  await s.idle();
}

/** Sign out from the account menu and wait for the sign-in screen. */
export async function signOut(s) {
  await s.page.click('[data-testid="user-menu"]');
  await s.page.waitForSelector('[data-testid="sign-out"]', { visible: true });
  await s.navigating(async () => {
    await s.page.click('[data-testid="sign-out"]');
    await s.page.waitForSelector('#email', { visible: true });
  });
}

/**
 * Screenshots of the current screen at 1440×900 and 390×844 into `dir` as `<name>-1440.png` / `<name>-390.png`
 * (`sizes: SIZES_3` adds 768×1024 as `<name>-768.png`). Restores the desktop viewport afterwards. `prepare(size)` runs
 * after each resize (e.g. to open the drawer). Switching to or from the phone (touch) viewport reloads the page.
 */
export async function shots(s, dir, name, { prepare, sizes = SIZES_2 } = {}) {
  fs.mkdirSync(dir, { recursive: true });
  for (const [label, vp] of sizes) {
    await s.page.setViewport(vp);
    await sleep(250);
    if (prepare) await prepare(label);
    await sleep(150);
    await s.page.screenshot({ path: path.join(dir, `${name}-${label}.png`) });
  }
  await s.page.setViewport(DESKTOP);
  await sleep(200);
}

/**
 * Run axe-core on the page. Serious and critical violations become problems (minor/moderate are printed).
 * `disable`: rule ids to skip, with a reason in the test.
 */
export async function axe(s, label, { disable = [] } = {}) {
  const src = fs.readFileSync(require.resolve('axe-core/axe.min.js'), 'utf8');
  await s.page.evaluate(src);
  const result = await s.page.evaluate(async (rules) => {
    const r = await window.axe.run(document, { resultTypes: ['violations'], rules: Object.fromEntries(rules.map((id) => [id, { enabled: false }])) });
    return r.violations.map((v) => ({ id: v.id, impact: v.impact, help: v.help, nodes: v.nodes.slice(0, 3).map((n) => n.target.join(' ')) }));
  }, disable);
  for (const v of result) {
    const line = `axe ${label}: ${v.impact} ${v.id} (${v.help}) at ${v.nodes.join(', ')}`;
    if (v.impact === 'serious' || v.impact === 'critical') s.problems.push({ step: label, what: line });
    console.error(`[${s.tag}] ${line}`);
  }
  return result;
}

/** No horizontal overflow at any of `widths` (px): the page must not scroll sideways. */
export async function noSidewaysScroll(s, label, widths = [320, 390, 768, 1024, 1440]) {
  for (const w of widths) {
    await s.page.setViewport({ width: w, height: 800 });
    await sleep(200);
    const over = await s.page.evaluate(() => {
      const root = document.scrollingElement;
      const docOver = root.scrollWidth - root.clientWidth;
      // Content of a box that scrolls (or clips) sideways and itself fits on screen does not overflow the page.
      const contained = (el) => {
        for (let p = el.parentElement; p && p !== document.body; p = p.parentElement) {
          if (getComputedStyle(p).overflowX !== 'visible') return p.getBoundingClientRect().right <= window.innerWidth + 1;
        }
        return false;
      };
      const wide = [...document.querySelectorAll('body *')]
        .filter((el) => {
          const r = el.getBoundingClientRect();
          const st = getComputedStyle(el);
          return r.width > 0 && r.right > window.innerWidth + 1 && st.position !== 'fixed' && !el.closest('[aria-hidden="true"]') && el.closest('.shell-side') === null && !contained(el);
        })
        .slice(0, 3)
        .map((el) => `${el.tagName.toLowerCase()}.${[...el.classList].join('.')}`);
      return { docOver, wide };
    });
    if (over.docOver > 0 || over.wide.length) {
      s.problems.push({ step: label, what: `sideways overflow at ${w}px: document +${over.docOver}px; ${over.wide.join(', ')}` });
      console.error(`[${s.tag}] sideways overflow at ${w}px (${label}): +${over.docOver}px ${over.wide.join(', ')}`);
    }
  }
  await s.page.setViewport(DESKTOP);
  await sleep(200);
}

/** A token for API seeding from Node (not through the page). */
export async function apiToken(base, user = ADMIN) {
  const r = await fetch(`${base.replace(/\/$/, '')}/api/v1/auths/signin`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ email: user.email, password: user.password }),
  });
  if (!r.ok) throw new Error(`signin for seeding failed: ${r.status} ${await r.text()}`);
  return (await r.json()).token;
}

/** An authenticated API call from Node (seeding test data). Returns the parsed JSON. */
export async function api(base, token, method, p, body) {
  const r = await fetch(`${base.replace(/\/$/, '')}${p}`, {
    method,
    headers: { Authorization: `Bearer ${token}`, ...(body !== undefined ? { 'Content-Type': 'application/json' } : {}) },
    body: body !== undefined ? JSON.stringify(body) : undefined,
  });
  const t = await r.text();
  if (!r.ok) throw new Error(`${method} ${p}: ${r.status} ${t}`);
  return t ? JSON.parse(t) : null;
}

/** Print the summary, close the browser, and exit (non-zero on a failed step or any problem). */
export async function finish(s, err) {
  if (err) console.error(`[${s.tag}] FAILED: ${err.stack || err}`);
  await s.close();
  const failed = s.steps.filter((x) => !x.ok);
  const slow = s.steps.filter((x) => x.ok).sort((a, b) => b.ms - a.ms).slice(0, 3);
  if (slow.length) console.error(`[${s.tag}] slowest steps: ${slow.map((x) => `${(x.ms / 1000).toFixed(1)} s ${x.step}`).join('; ')}`);
  console.error(`[${s.tag}] ${s.steps.length - failed.length}/${s.steps.length} steps ok, ${s.problems.length} problems`);
  for (const p of s.problems) console.error(`[${s.tag}]   - ${p.step}: ${p.what}`);
  process.exit(err || failed.length || s.problems.length ? 1 : 0);
}
