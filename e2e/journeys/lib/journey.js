// Shared plumbing of the cross-feature journeys (e2e/journeys/*.mjs). A .js module, so scripts/e2e.sh does not run it.
//
// Journeys go through the real UI of several features in one story, with several people at once: each person gets
// their own browser profile (`person`), so cookies, sessions and realtime connections are separate, and their console
// errors count as problems of the run.
import { spawn } from 'node:child_process';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { DESKTOP, sleep, waitFor } from '../../lib.mjs';

const HERE = path.dirname(fileURLToPath(import.meta.url));
export const REPO = path.resolve(HERE, '../../..');
/** Screenshots of the journeys: reports/ar-integrate/journeys/ (override with ATRIUM_SHOTS). */
export const SHOTS = process.env.ATRIUM_SHOTS || path.join(REPO, 'reports/ar-integrate/journeys');

/**
 * Another person at their own computer: a fresh browser profile (no shared cookies) in the same Chrome. Returns
 * `{ page, s }` where `s` is the test's handle with this page, for the helpers that take `s`. Console and page errors
 * are problems of the run, except a signed-out `GET /me` (401) and declared `expectConsole` patterns.
 */
export async function person(s, label, { expectConsole = [] } = {}) {
  const ctx = await s.browser.createBrowserContext();
  const page = await ctx.newPage();
  page.setDefaultTimeout(15000);
  await page.setViewport(DESKTOP);
  const problem = (what) => {
    s.problems.push({ step: `${label}`, what });
    console.error(`[${s.tag}] PROBLEM (${label}): ${what}`);
  };
  page.on('pageerror', (err) => problem(`page error: ${err.message || err}`));
  page.on('console', (m) => {
    if (m.type() !== 'error') return;
    const text = m.text();
    if (expectConsole.some((re) => re.test(text))) return;
    if (/^Failed to load resource: the server responded with a status of 401/.test(text) && /\/api\/v1\/me$/.test(m.location()?.url || '')) return;
    problem(`console error: ${text}`);
  });
  return { page, ctx, s: { ...s, page } };
}

/** Sign `user` in on `page` through /auth and wait for the shell. */
export async function signInOn(s, page, user) {
  await page.goto(`${s.BASE}/auth`, { waitUntil: 'domcontentloaded' });
  await page.waitForSelector('#email', { visible: true });
  await page.type('#email', user.email);
  await page.type('#password', user.password);
  await page.click('[data-testid="auth-submit"]');
  await page.waitForSelector('[data-testid="sidebar"]', { visible: true, timeout: 20000 });
}

/** The page's text matches `re` (waits). */
export async function expectText(page, re, timeout = 15000) {
  await waitFor(async () => re.test(await page.evaluate(() => document.body.innerText)), { timeout, what: `text ${re}` });
}

/** A toast whose text matches `re` appears on `page`. */
export async function expectToast(page, re, timeout = 15000) {
  await waitFor(() => page.$$eval('[data-testid="toast"]', (els, src) => els.some((e) => new RegExp(src).test(e.innerText)), re.source), {
    timeout,
    what: `toast ${re}`,
  });
}

/** Click `sel` with the element's own click() (a toast may cover it). */
export async function press(page, sel, timeout = 15000) {
  const el = await page.waitForSelector(sel, { visible: true, timeout });
  await el.evaluate((e) => e.click());
}

/** Replace the text of `#id` on `page`. */
export async function type(page, id, text) {
  const el = await page.waitForSelector(`#${id}`, { visible: true });
  await el.evaluate((e) => {
    e.focus();
    try {
      e.select();
    } catch {}
  });
  await page.keyboard.press('Backspace');
  if (text) await page.keyboard.type(text);
}

/** Start `owc mock-llm` on `port` (for a server started without backend.sh); resolves once it answers. */
export async function startMockLlm(port, args = ['--latency-ms', '5']) {
  const owc = process.env.OWC || '/mnt/nebula/excal/dev0/clean-refs/tools/owc';
  const child = spawn(owc, ['mock-llm', '--port', String(port), ...args], { stdio: 'ignore' });
  process.on('exit', () => child.exitCode === null && child.kill('SIGKILL'));
  await waitFor(
    async () => {
      if (child.exitCode !== null) throw new Error('owc mock-llm exited');
      try {
        return (await fetch(`http://127.0.0.1:${port}/v1/models`)).ok;
      } catch {
        return false;
      }
    },
    { what: 'the mock LLM', timeout: 15000 },
  );
  return {
    async stop() {
      if (child.exitCode !== null) return;
      child.kill('SIGTERM');
      for (let i = 0; i < 50 && child.exitCode === null; i++) await sleep(100);
      if (child.exitCode === null) child.kill('SIGKILL');
    },
  };
}

/** The ids of the chat models `token`'s user may use (GET /models). */
export async function visibleModels(seed, user) {
  return (await seed.call('GET', '/api/v1/models?limit=200', undefined, user)).items.map((m) => m.id).sort();
}
