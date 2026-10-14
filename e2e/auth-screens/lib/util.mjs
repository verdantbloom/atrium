// Small helpers shared by the auth-screens e2e files (and reused by settings-account and memories-voice).
import { spawn, execFile } from 'node:child_process';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { DESKTOP, sleep, waitFor } from '../../lib.mjs';

const HERE = path.dirname(fileURLToPath(import.meta.url));
export const ATRIUM = path.resolve(HERE, '../../..');
/** Screenshots of this task go to reports/ar-account-voice/ (ATRIUM_SHOTS overrides). */
export const SHOTS = process.env.ATRIUM_SHOTS || path.join(ATRIUM, 'reports/ar-account-voice');

// 390×844 at 2x like lib.mjs's PHONE, but without `isMobile`/`hasTouch`: switching those makes Chrome reload the
// page, which would lose the state being photographed (an error, a notice). Atrium's layout depends on width only.
const PHONE_KEEP = { width: 390, height: 844, deviceScaleFactor: 2 };

/** Screenshots `<name>-1440.png` and `<name>-390.png` of the current state, without reloading the page. */
export async function shotsKeep(s, name, page = s.page) {
  fs.mkdirSync(SHOTS, { recursive: true });
  // Toasts of earlier steps would cover the screen being shown.
  await page.$$eval('.ui-toast button', (els) => els.forEach((b) => b.click())).catch(() => {});
  for (const [label, vp] of [['1440', DESKTOP], ['390', PHONE_KEEP]]) {
    await page.setViewport(vp);
    await sleep(350);
    await page.screenshot({ path: path.join(SHOTS, `${name}-${label}.png`) });
  }
  await page.setViewport(DESKTOP);
  await sleep(200);
}

/** Visible text of the page's main area and of any open dialog. */
export const mainText = (page) =>
  page.evaluate(() => [...document.querySelectorAll('[role="dialog"]'), document.querySelector('#main') || document.body].map((e) => e.innerText || '').join('\n'));

export const expectText = (page, re, timeout = 15000) => waitFor(async () => re.test(await mainText(page)), { what: `text ${re}`, timeout });

/** Replace an input's value through the keyboard (so React sees it). */
export async function fill(page, sel, value) {
  await page.waitForSelector(sel, { visible: true });
  await page.focus(sel);
  await page.$eval(sel, (e) => e.select());
  await page.keyboard.press('Backspace');
  const left = await page.$eval(sel, (e) => e.value);
  if (left) throw new Error(`could not clear ${sel}`);
  if (value) await page.type(sel, value);
}

/** Text of the sign-in error once it shows. */
export async function authError(page) {
  await page.waitForSelector('[data-testid="auth-error"]', { visible: true });
  return page.$eval('[data-testid="auth-error"]', (e) => e.textContent.trim());
}

/** A toast whose text matches `re` appears. */
export async function expectToast(page, re, timeout = 15000) {
  await waitFor(() => page.$$eval('.ui-toast', (els, src) => els.some((e) => new RegExp(src).test(e.innerText)), re.source), { timeout, what: `toast ${re}` });
}

/** The value of a select inside the element with data-testid `testId`. */
export const selectValue = (page, testId) => page.$eval(`[data-testid="${testId}"] select`, (e) => e.value);

/** Pick an option of the native select inside the element with data-testid `testId`. */
export async function choose(page, testId, value) {
  const select = `[data-testid="${testId}"] select`;
  await page.waitForSelector(`${select}:not([disabled])`, { visible: true });
  await page.select(select, value);
}

/** A switch's state by its accessible name. */
export const toggleState = (page, label) =>
  page.$eval(`button[role="switch"][aria-label="${label}"]`, (e) => ({ on: e.getAttribute('aria-checked') === 'true', disabled: e.disabled || e.getAttribute('aria-disabled') === 'true' }));

/** Click a switch by its accessible name and wait until it shows the other state. */
export async function flip(page, label) {
  const sel = `button[role="switch"][aria-label="${label}"]`;
  await page.waitForSelector(sel, { visible: true });
  const before = await page.$eval(sel, (e) => e.getAttribute('aria-checked'));
  await page.$eval(sel, (e) => e.scrollIntoView({ block: 'center' }));
  await page.click(sel);
  await waitFor(async () => (await page.$eval(sel, (e) => e.getAttribute('aria-checked'))) !== before, { what: `switch "${label}" flips` });
}

/**
 * A server with no account yet (first-run setup), on the port of `base` (the e2e backend is stopped first): the same
 * environment as scripts/backend.sh, without the seeded admin. On Postgres (ATRIUM_DATABASE_URL) the database is
 * emptied with ATRIUM_DB_RESET first. `stop()` kills it by PID.
 */
export async function bareServer(base) {
  const port = new URL(base).port;
  const backend = path.join(ATRIUM, 'scripts/backend.sh');
  await new Promise((ok, fail) => execFile(backend, [port, 'stop'], (err) => (err ? fail(err) : ok())));
  const pg = process.env.ATRIUM_DATABASE_URL;
  if (pg && process.env.ATRIUM_DB_RESET) {
    await new Promise((ok, fail) => execFile('sh', ['-c', process.env.ATRIUM_DB_RESET], { cwd: ATRIUM }, (err) => (err ? fail(err) : ok())));
  }
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'atrium-bare-'));
  fs.mkdirSync(path.join(dir, 'data'));
  const headers = {};
  for (const line of fs.readFileSync(path.join(ATRIUM, 'scripts/security-headers.env'), 'utf8').split('\n')) {
    const m = /^([A-Z_]+)="(.*)"$/.exec(line.trim());
    if (m) headers[m[1]] = m[2];
  }
  const server = process.env.ATRIUM_SERVER || '/mnt/nebula/excal/dev0/atrium-worktrees/_server/build/install/atrium-server';
  const env = {
    ...process.env,
    ...headers,
    ATRIUM_PORT: port,
    ATRIUM_HOST: '127.0.0.1',
    ATRIUM_PUBLIC_URL: base.replace(/\/$/, ''),
    ATRIUM_DATA_DIR: path.join(dir, 'data'),
    ATRIUM_DATABASE_URL: pg || `sqlite:${path.join(dir, 'data/atrium.db')}`,
    ATRIUM_SECRET_KEY: process.env.ATRIUM_SECRET_KEY || 'YXRyaXVtLWUyZS10ZXN0LXNlY3JldC1rZXktMzItYnl0ZXM=',
    ATRIUM_FRONTEND_DIR: process.env.ATRIUM_DIST || path.join(ATRIUM, 'build/dist/js/productionExecutable'),
    ATRIUM_LOG_FORMAT: 'text',
    ATRIUM_LOG_LEVEL: 'warn',
    ATRIUM_RATE_AUTH: process.env.ATRIUM_RATE_AUTH || '300/m',
    ATRIUM_RATE_RUNS: process.env.ATRIUM_RATE_RUNS || '300/m',
    ATRIUM_SHUTDOWN_GRACE_SECONDS: '2',
  };
  const log = fs.openSync(path.join(dir, 'server.log'), 'a');
  const child = spawn(path.join(server, 'bin/atrium-server'), [], { env, stdio: ['ignore', log, log] });
  const kill = async () => {
    if (child.exitCode !== null) return;
    child.kill('SIGTERM');
    for (let i = 0; i < 100 && child.exitCode === null; i++) await sleep(100);
    if (child.exitCode === null) child.kill('SIGKILL');
  };
  process.on('exit', () => child.exitCode === null && child.kill('SIGKILL'));
  try {
    await waitFor(async () => {
      if (child.exitCode !== null) throw new Error(`the bare server exited: ${fs.readFileSync(path.join(dir, 'server.log'), 'utf8').slice(-1500)}`);
      try {
        return (await fetch(`${base.replace(/\/$/, '')}/health/ready`)).ok;
      } catch {
        return false;
      }
    }, { timeout: 90000, interval: 250, what: 'the bare server' });
  } catch (e) {
    await kill();
    throw e;
  }
  return {
    async stop() {
      await kill();
      fs.rmSync(dir, { recursive: true, force: true });
    },
  };
}

/** Sign out from the account menu and wait for the sign-in card (whichever form it shows). */
export async function signOutToCard(s) {
  await s.page.click('[data-testid="user-menu"]');
  await s.page.waitForSelector('[data-testid="sign-out"]', { visible: true });
  await s.navigating(async () => {
    await s.page.click('[data-testid="sign-out"]');
    // A single sign-on session goes through the provider's logout and back to /auth (page loads in between), so
    // poll rather than wait on one document.
    await waitFor(
      async () =>
        /^\/auth/.test(new URL(s.page.url()).pathname) &&
        (await s.page.$eval('[data-testid="auth-card"]', (e) => e.getBoundingClientRect().height > 0).catch(() => false)),
      { what: 'the sign-in card', timeout: 20000 },
    );
  });
}

/** Click an element after scrolling it to the middle of the screen (toasts sit in the bottom corner). */
export async function clickCentered(page, sel) {
  await page.waitForSelector(sel, { visible: true });
  await page.$eval(sel, (e) => e.scrollIntoView({ block: 'center' }));
  await page.click(sel);
}
