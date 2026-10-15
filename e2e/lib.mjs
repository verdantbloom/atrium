// Atrium e2e plumbing: headless Chrome (puppeteer-core + the system Chrome) against the real atrium-server
// (scripts/backend.sh: fresh database, `owc mock-llm` as the only connection, the admin seeded through setup).
//
// Every test records "problems": console errors, page errors, failed requests, HTTP >= 400 (unless the test
// declares it expected with s.expectHttp), and realtime `error` frames (unless declared with s.expectRealtimeError).
// A run passes only with none.
//
//   import { launch, signIn, shots, axe, noSidewaysScroll, finish, seeder } from '../lib.mjs';
//   const s = await launch(process.argv[2], { tag: 'notes', out: 'reports/notes' });
//   const seed = await seeder(s.BASE);                // Atrium API v1 as the admin (bearer token), for test data
//   const bob = await seed.user({ name: 'Bob' });     // a user who can sign in
//   await s.step('sign in', () => signIn(s, bob));
//   ...
//   await finish(s);   // prints a summary, exits non-zero on failures or problems
//
// Seed data only through the API (never the database).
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
  // A signed-out page load asks `GET /me` and gets 401: that is how the app learns there is no session.
  const expected = [{ status: 401, path: /^\/api\/v1\/me$/, method: 'GET', seen: 0 }];
  const expectedAborts = [];
  const expectedFailures = [];
  // Requests per path (ids folded), printed by finish() with E2E_REQUESTS=1: to find request storms.
  const requestCounts = new Map();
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
    const accept = e.request.headers.Accept || e.request.headers.accept || '';
    // Event streams (runs) stay open by design: `idle` does not wait for them and closing one is not a failure.
    const stream = accept.includes('text/event-stream');
    requestCounts.set(new URL(e.request.url).pathname.replace(/[0-9a-f]{8}-[0-9a-f-]{27}/g, ':id'), (requestCounts.get(new URL(e.request.url).pathname.replace(/[0-9a-f]{8}-[0-9a-f-]{27}/g, ':id')) || 0) + 1);
    inflight.set(e.requestId, { method: e.request.method, url: e.request.url, path: new URL(e.request.url).pathname, type: e.type, loaderId: e.loaderId, stream, at: Date.now() });
  });
  cdp.on('Network.responseReceived', (e) => {
    const r = inflight.get(e.requestId);
    if (!r) return;
    r.status = e.response.status;
    if (r.status === 204 || r.status === 304) {
      // no body: some Chrome versions report no loadingFinished for these
    }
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
      // Cancelled by a navigation, a closed event stream, or the app dropping a read it no longer needs (an effect
      // re-run aborts its superseded GET). An aborted write (POST/PUT/PATCH/DELETE) is still a problem, unless the
      // test declared it (s.expectAbort: e.g. speech streamed by a POST that "Stop" cuts off).
      if (navigating > 0 || r.stream || r.path === '/api/v1/realtime' || r.method === 'GET' || r.method === 'HEAD') return;
      if (expectedAborts.some((x) => x.path.test(r.path) && (!x.method || x.method === r.method))) return;
      // Already answered 204: the server did the write and there is no body left to load. Chrome sometimes reports
      // such a request cancelled afterwards (its net log shows it completed), e.g. one of two `POST .../read` at once.
      if (r.status === 204) return;
    }
    if (expectedFailures.some((x) => x.path.test(r.path) && (!x.method || x.method === r.method))) return;
    problem(`request failed (${e.errorText}): ${r.method} ${r.path}`);
  });
  // The realtime socket (spec/realtime.md): every frame is kept in `s.frames`; `error` frames are problems unless
  // expected; closes other than 1000 (sign-out), 1001/1012 (server restart) and 4401 (session ended) are problems.
  const frames = [];
  const expectedRt = [];
  const sockets = new Map();
  cdp.on('Network.webSocketCreated', (e) => sockets.set(e.requestId, e.url));
  cdp.on('Network.webSocketFrameReceived', (e) => {
    let f;
    try {
      f = JSON.parse(e.response.payloadData);
    } catch {
      problem(`realtime: a frame that is not JSON: ${e.response.payloadData.slice(0, 120)}`);
      return;
    }
    frames.push({ at: Date.now(), dir: 'in', ...f });
    if (f.type === 'error') {
      const ok = expectedRt.find((x) => x.code === f.code);
      if (ok) ok.seen++;
      else problem(`realtime error frame: ${JSON.stringify(f).slice(0, 300)}`);
    }
  });
  cdp.on('Network.webSocketFrameSent', (e) => {
    try {
      frames.push({ at: Date.now(), dir: 'out', ...JSON.parse(e.response.payloadData) });
    } catch {
      problem(`realtime: sent a frame that is not JSON`);
    }
  });
  let reconnects = false;
  cdp.on('Network.webSocketFrameError', (e) => {
    if (reconnects && /connection establishment/i.test(e.errorMessage)) return;
    problem(`realtime frame error: ${e.errorMessage}`);
  });
  const expectedConsole = [];
  page.on('console', (m) => {
    if (m.type() !== 'error') return;
    if (expectedConsole.some((re) => re.test(m.text()))) return;
    if (reconnects && /WebSocket connection to .* failed/.test(m.text())) return;
    // Chrome logs every HTTP error response as "Failed to load resource"; expected ones are not problems.
    const failed = /^Failed to load resource: the server responded with a status of (\d+)/.exec(m.text());
    if (failed && m.location()?.url) {
      const u = new URL(m.location().url);
      const status = Number(failed[1]);
      if (u.origin === origin && expected.some((x) => x.status === status && x.path.test(u.pathname))) return;
    }
    problem(`console error: ${m.text()}${failed ? ` (${m.location()?.url || 'no URL'})` : ''}`);
  });
  page.on('pageerror', (err) => problem(`page error: ${err.message || err}`));

  const s = {
    BASE,
    page,
    requestCounts,
    browser,
    problems,
    steps,
    out,
    tag,
    /** Realtime frames seen by the page: `{ at, dir: 'in'|'out', type, topic, event, data, ... }`. */
    frames,
    /**
     * The test takes the server away (a restart): the browser's own errors for refused reconnect attempts are expected.
     */
    expectReconnects() {
      reconnects = true;
    },
    /** Declare console errors the test causes on purpose (e.g. the browser's own "WebSocket connection failed" while the server restarts). */
    expectConsole(re) {
      expectedConsole.push(re);
    },
    /** Declare a realtime `error` frame the test causes on purpose (e.g. `not_found` for another user's chat). */
    expectRealtimeError(code) {
      expectedRt.push({ code, seen: 0 });
    },
    /** Wait for a realtime frame (received or sent: `f.dir`) matching `pred`, seen after `since` (a Date.now() value). */
    async frame(pred, { since = 0, timeout = 15000, what = 'realtime frame' } = {}) {
      return waitFor(() => frames.find((f) => f.at >= since && pred(f)), { timeout, what });
    },
    /** Declare requests the app cuts off on purpose (e.g. a streamed `POST /audio/speech` that "Stop" ends). */
    expectAbort(pathRe, method) {
      expectedAborts.push({ path: pathRe, method });
    },
    /**
     * Declare requests the test makes fail on purpose (e.g. the Python sandbox's reads of the API, which the browser
     * blocks: an opaque origin gets no CORS answer).
     */
    expectFailure(pathRe, method) {
      expectedFailures.push({ path: pathRe, method });
    },
    /** Declare an HTTP error the test causes on purpose (e.g. 400 on a wrong password). */
    expectHttp(status, pathRe, method) {
      expected.push({ status, path: pathRe, method, seen: 0 });
    },
    /**
     * Another tab in the same browser (same cookies), with console and page errors recorded as problems. Close it
     * with `await p.close()`.
     */
    async newPage() {
      const p = await browser.newPage();
      p.setDefaultTimeout(15000);
      p.on('pageerror', (err) => problem(`page error (tab 2): ${err.message || err}`));
      p.on('console', (m) => {
        if (m.type() !== 'error' || expectedConsole.some((re) => re.test(m.text()))) return;
        if (/^Failed to load resource: the server responded with a status of 401/.test(m.text()) && /\/api\/v1\/me$/.test(m.location()?.url || '')) return;
        problem(`console error (tab 2): ${m.text()}`);
      });
      return p;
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
    /** Wait until no same-origin HTTP request (other than event streams and the socket) has been in flight for `quiet` ms. */
    async idle(quiet = 500, timeout = 15000) {
      const t0 = Date.now();
      let since = Date.now();
      const waiting = (r) => !r.orphan && !r.stream && r.path !== '/api/v1/realtime';
      while (Date.now() - t0 < timeout) {
        const busy = [...inflight.values()].some(waiting);
        if (busy) since = Date.now();
        else if (Date.now() - since >= quiet) return;
        await sleep(50);
      }
      const open = [...inflight.values()].filter(waiting).map((r) => `${r.method} ${r.path} (${r.status ? `answered ${r.status}, body unread` : 'no answer'}, ${Date.now() - r.at} ms)`);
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

/** Replace the value of the input `sel` by typing (select all, delete, type), so React sees every change. */
export async function retype(s, sel, value, page = s.page) {
  await page.click(sel);
  await page.keyboard.down('Control');
  await page.keyboard.press('KeyA');
  await page.keyboard.up('Control');
  await page.keyboard.press('Backspace');
  await page.type(sel, value);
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

/** Problem details (README §10) of a failed API call from Node. */
export class ApiError extends Error {
  constructor(method, p, status, body) {
    let problem = null;
    try {
      problem = JSON.parse(body);
    } catch {}
    super(`${method} ${p}: ${status} ${problem?.code ?? ''} ${problem?.detail ?? body.slice(0, 300)}`);
    this.status = status;
    this.code = problem?.code ?? null;
    this.problem = problem;
  }
}

/**
 * A session token (`ats_…`) for API calls from Node: `POST /api/v1/auth/sign-in` with `tokenDelivery: body` (no
 * cookie, so no CSRF `Origin` needed). Defaults to the admin.
 */
export async function apiToken(base, user = ADMIN) {
  const r = await fetch(`${base.replace(/\/$/, '')}/api/v1/auth/sign-in`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ email: user.email, password: user.password, tokenDelivery: 'body' }),
  });
  const t = await r.text();
  if (!r.ok) throw new ApiError('POST', '/api/v1/auth/sign-in', r.status, t);
  return JSON.parse(t).token;
}

/**
 * An authenticated Atrium API v1 call from Node (bearer token). Returns the parsed JSON (null for 204). Throws
 * ApiError (with `.status`, `.code`) on a problem. `opts.headers` adds headers (If-Match, Idempotency-Key, Accept).
 */
export async function api(base, token, method, p, body, opts = {}) {
  const r = await fetch(`${base.replace(/\/$/, '')}${p}`, {
    method,
    headers: { Authorization: `Bearer ${token}`, ...(body !== undefined ? { 'Content-Type': 'application/json' } : {}), ...(opts.headers || {}) },
    body: body !== undefined ? JSON.stringify(body) : undefined,
  });
  const t = await r.text();
  if (!r.ok) throw new ApiError(method, p, r.status, t);
  if (opts.raw) return t;
  return t ? JSON.parse(t) : null;
}

let seq = 0;
/** A unique suffix for names and emails within a run. */
export const uniq = () => `${Date.now().toString(36)}${(seq++).toString(36)}`;

/**
 * Test data through Atrium API v1 as the admin. Every helper returns the server's resource.
 *
 *   const seed = await seeder(s.BASE);
 *   const ann = await seed.user({ name: 'Ann' });            // role user, password 'atrium-test-pw'
 *   await seed.shareModels();                                 // base models usable by everyone (they are admin-only by default)
 *   const chat = await seed.chat({ title: 'Q3', message: 'Hello' }, ann);   // a chat with a finished reply, owned by ann
 */
export async function seeder(base, admin = ADMIN) {
  const B = base.replace(/\/$/, '');
  const adminToken = await apiToken(B, admin);
  const tokens = new Map([[admin.email, adminToken]]);
  const tokenOf = async (user) => {
    if (!user || user.email === admin.email) return adminToken;
    if (!tokens.has(user.email)) tokens.set(user.email, await apiToken(B, user));
    return tokens.get(user.email);
  };
  const call = async (method, p, body, as, opts) => {
    try {
      return await api(B, await tokenOf(as), method, p, body, opts);
    } catch (e) {
      // The test ended that user's sessions (sign out everywhere, a password change): sign in again once.
      if (e.status !== 401 || !as || as.email === admin.email) throw e;
      tokens.delete(as.email);
      return api(B, await tokenOf(as), method, p, body, opts);
    }
  };
  const seed = {
    base: B,
    admin,
    token: adminToken,
    tokenOf,
    /** `call(method, path, body?, asUser?, opts?)`: any operation, as the admin or `asUser`. */
    call,
    /** A user who can sign in: `{ ...user, email, password, id }`. role: user | admin | pending. */
    async user({ name = `User ${uniq()}`, email, password = 'atrium-test-pw', role = 'user' } = {}) {
      const mail = email || `${name.toLowerCase().replace(/[^a-z0-9]+/g, '.')}.${uniq()}@atrium.test`;
      const u = await call('POST', '/api/v1/users', { name, email: mail, password, role });
      return { ...u, email: mail, password, name };
    },
    async group({ name = `Group ${uniq()}`, memberIds = [], permissions } = {}) {
      return call('POST', '/api/v1/groups', { name, memberIds, ...(permissions ? { permissions } : {}) });
    },
    async addToGroup(groupId, userId) {
      return call('PUT', `/api/v1/groups/${groupId}/members/${userId}`);
    },
    /** The chat models (GET /models as the admin). */
    async models() {
      return (await call('GET', '/api/v1/models?limit=200')).items;
    },
    /** Let every signed-in user use these base models (default: all of them). */
    async shareModels(ids) {
      const list = ids || (await seed.models()).map((m) => m.id);
      for (const id of list) await call('PATCH', `/api/v1/models/${encodeURIComponent(id)}`, { access: { everyone: 'read', grants: [] } });
      return list;
    },
    /** A stored setting section (merge patch), e.g. `settings('auth', { signupEnabled: true })`. */
    async settings(section, patch) {
      return call('PATCH', `/api/v1/admin/settings/${section}`, patch);
    },
    async banner(fields = {}) {
      return call('POST', '/api/v1/banners', { kind: 'info', content: `Banner ${uniq()}`, dismissible: true, ...fields });
    },
    /**
     * A chat of `as` (default admin). With `message`, the first message is sent and its reply awaited (the run
     * finishes with the mock LLM), so the chat has a title and a finished answer.
     */
    async chat({ model = 'mock', title, message, projectId } = {}, as) {
      const chat = await call('POST', '/api/v1/chats', { models: [model], ...(title ? { title } : {}), ...(projectId ? { projectId } : {}) }, as);
      if (message) await seed.send(chat.id, message, { model }, as);
      return call('GET', `/api/v1/chats/${chat.id}`, undefined, as);
    },
    /** Send a message (JSON answer) and wait until its run finished. Returns `{ userMessage, run }` with the final run. */
    async send(chatId, content, { model = 'mock', parentId } = {}, as) {
      let parent = parentId;
      if (parent === undefined) parent = (await call('GET', `/api/v1/chats/${chatId}`, undefined, as)).activeLeafId ?? null;
      const res = await call('POST', `/api/v1/chats/${chatId}/messages`, { parentId: parent, content, models: [model] }, as);
      const run = await seed.waitRun(res.run.id, as);
      return { userMessage: res.userMessage, run };
    },
    async waitRun(runId, as, timeout = 60000) {
      return waitFor(
        async () => {
          const r = await call('GET', `/api/v1/runs/${runId}`, undefined, as);
          return ['completed', 'failed', 'cancelled'].includes(r.status) ? r : null;
        },
        { timeout, interval: 200, what: `run ${runId} to finish` },
      );
    },
    async project({ name = `Project ${uniq()}`, instructions } = {}, as) {
      return call('POST', '/api/v1/projects', { name, ...(instructions ? { instructions } : {}) }, as);
    },
    async knowledgeBase({ name = `Knowledge ${uniq()}`, description = '' } = {}, as) {
      return call('POST', '/api/v1/knowledge-bases', { name, description }, as);
    },
    async prompt({ command = `p${uniq()}`, name = 'A prompt', content = 'Summarise: {{CLIPBOARD}}' } = {}, as) {
      return call('POST', '/api/v1/prompts', { command, name, content }, as);
    },
    async note({ title = `Note ${uniq()}`, content = '' } = {}, as) {
      return call('POST', '/api/v1/notes', { title, content }, as);
    },
    async memory({ content = `Likes tea ${uniq()}` } = {}, as) {
      return call('POST', '/api/v1/memories', { content }, as);
    },
    /** Upload a file (multipart) as `as`; returns the FileUploadResult. */
    async file({ name = 'note.txt', content = 'hello', type = 'text/plain', purpose = 'chat_attachment' } = {}, as) {
      const form = new FormData();
      form.append('file', new Blob([content], { type }), name);
      form.append('purpose', purpose);
      const r = await fetch(`${B}/api/v1/files`, { method: 'POST', headers: { Authorization: `Bearer ${await tokenOf(as)}` }, body: form });
      const t = await r.text();
      if (!r.ok) throw new ApiError('POST', '/api/v1/files', r.status, t);
      return JSON.parse(t);
    },
    /** End every session of `user` (as on "sign out everywhere"): open pages get 401 session_expired / socket 4401. */
    async signOutEverywhere(user) {
      return call('POST', '/api/v1/auth/sign-out', { scope: 'all' }, user);
    },
  };
  return seed;
}

/**
 * Restart the server of `scripts/backend.sh <port> start` (same data): it closes sockets with 1012 and comes back.
 * Only for suites run by scripts/e2e.sh (or a backend started by hand with backend.sh).
 */
export async function restartServer(base) {
  const { execFile } = await import('node:child_process');
  const port = new URL(base).port;
  const script = path.join(path.dirname(new URL(import.meta.url).pathname), '..', 'scripts', 'backend.sh');
  await new Promise((resolve, reject) =>
    execFile(script, [port, 'restart'], (err, _out, errOut) => (err ? reject(new Error(`backend.sh restart failed: ${errOut}`)) : resolve())),
  );
}

/** Print the summary, close the browser, and exit (non-zero on a failed step or any problem). */
export async function finish(s, err) {
  if (err) console.error(`[${s.tag}] FAILED: ${err.stack || err}`);
  if (process.env.E2E_REQUESTS) {
    const top = [...s.requestCounts].sort((a, b) => b[1] - a[1]).slice(0, 15);
    console.error(`[${s.tag}] requests: ${[...s.requestCounts.values()].reduce((a, b) => a + b, 0)}; most: ${top.map(([p, n]) => `${n} ${p}`).join(', ')}`);
  }
  await s.close();
  const failed = s.steps.filter((x) => !x.ok);
  const slow = s.steps.filter((x) => x.ok).sort((a, b) => b.ms - a.ms).slice(0, 3);
  if (slow.length) console.error(`[${s.tag}] slowest steps: ${slow.map((x) => `${(x.ms / 1000).toFixed(1)} s ${x.step}`).join('; ')}`);
  console.error(`[${s.tag}] ${s.steps.length - failed.length}/${s.steps.length} steps ok, ${s.problems.length} problems`);
  for (const p of s.problems) console.error(`[${s.tag}]   - ${p.step}: ${p.what}`);
  process.exit(err || failed.length || s.problems.length ? 1 : 0);
}
