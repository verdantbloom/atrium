// security: permissions in the UI. A normal user and a pending user can't see or reach admin screens and actions
// (no admin request is even made: the server would refuse it, and the run fails on any unexpected 401/403), and the
// palette doesn't offer pages a permission turns off. Nothing crashes on the way.
//
//   node atrium/e2e/security/4-permissions.mjs http://127.0.0.1:21450
import { launch, signOut, shots, axe, noSidewaysScroll, finish, apiToken, api, waitFor, sleep } from '../lib.mjs';
import { SHOTS, armTraps, assertClean, signInVia } from './lib/sec.mjs';

const BASE = process.argv[2];
const s = await launch(BASE, { tag: 'security-permissions', out: SHOTS });
const { page } = s;
const run = Date.now().toString(36);

const UMA = { name: 'Uma User', email: `uma-${run}@atrium.test`, password: 'uma-pass-1' };
const PAT = { name: 'Pat Pending', email: `pat-${run}@atrium.test`, password: 'pat-pass-1' };

// Endpoints only an admin may call (contract/endpoints.json, auth "admin"), as path patterns.
const ADMIN_API = [
  /^\/api\/v1\/users\/?$/,
  /^\/api\/v1\/users\/all/,
  /^\/api\/v1\/users\/default\/permissions/,
  /^\/api\/v1\/users\/(?!user\/)[^/]+\/?$/,
  /^\/api\/v1\/groups\//,
  /^\/api\/v1\/auths\/admin\/config/,
  /^\/api\/v1\/configs\/(?!banners)/,
  /^\/openai\/config/,
  /^\/ollama\/config/,
  /^\/api\/v1\/retrieval\/config/,
  /^\/api\/v1\/evaluations\/config/,
  /^\/api\/v1\/audio\/config/,
  /^\/api\/v1\/images\/config/,
  /^\/api\/v1\/models\/base/,
  /^\/api\/v1\/functions\//,
];

const paths = [];
page.on('request', (r) => r.url().startsWith(BASE) && paths.push(new URL(r.url()).pathname));
const adminCalls = () => paths.filter((p) => ADMIN_API.some((re) => re.test(p)));

let admin;
let defaults;
let err;
try {
  await s.step('seed a user, a pending user, and turn notes off for users', async () => {
    admin = await apiToken(BASE);
    await api(BASE, admin, 'POST', '/api/v1/auths/add', { ...UMA, role: 'user' });
    await api(BASE, admin, 'POST', '/api/v1/auths/add', { ...PAT, role: 'pending' });
    defaults = await api(BASE, admin, 'GET', '/api/v1/users/default/permissions');
    await api(BASE, admin, 'POST', '/api/v1/users/default/permissions', { ...defaults, features: { ...defaults.features, notes: false } });
    await armTraps(page);
  });

  await s.step('a user sees no admin entries in the sidebar, the account menu or the palette', async () => {
    await signInVia(s, '', UMA);
    if (await page.$('[data-testid="sidebar"] a[href^="/admin"]')) throw new Error('admin link in the sidebar');
    await page.click('[data-testid="user-menu"]');
    await page.waitForSelector('[role="menu"]', { visible: true });
    const menu = await page.$eval('[role="menu"]', (e) => e.innerText);
    if (/\bAdmin\b/.test(menu)) throw new Error(`account menu offers: ${menu}`);
    await page.keyboard.press('Escape');
    await page.keyboard.down('Control');
    await page.keyboard.press('/');
    await page.keyboard.up('Control');
    await page.waitForSelector('[data-testid="command-palette"] input', { visible: true });
    for (const q of ['admin', 'users', 'connections', 'notes']) {
      await page.$eval('[data-testid="command-palette"] input', (e) => {
        e.select();
      });
      await page.type('[data-testid="command-palette"] input', q);
      await sleep(150);
      const items = await page.$$eval('[data-testid="command-palette"] [role="option"]', (els) => els.map((e) => e.innerText.trim()));
      const bad = items.filter((t) => /^Admin|Go to (Admin|Users|Connections|Notes)$|New note/.test(t));
      if (bad.length) throw new Error(`palette offers "${q}": ${bad.join(', ')}`);
    }
    await page.keyboard.press('Escape');
    await s.idle();
    await assertClean(s, 'user shell');
  });

  await s.step('admin pages say "Admins only" and load nothing', async () => {
    for (const p of ['/admin', '/admin/users', '/admin/connections', '/admin/settings']) {
      await s.goto(p);
      await waitFor(async () => /Admins only|Not found/i.test(await page.evaluate(() => document.body.innerText)), { what: `${p} refused` });
      await s.idle();
    }
    if (adminCalls().length) throw new Error(`admin endpoints called: ${adminCalls().join(', ')}`);
    await s.goto('/admin/users');
    await page.waitForFunction(() => /Admins only/.test(document.body.innerText));
    await shots(s, SHOTS, 'forbidden', { prepare: () => page.waitForFunction(() => /Admins only/.test(document.body.innerText)) });
    await page.waitForFunction(() => /Admins only/.test(document.body.innerText));
    await axe(s, 'forbidden');
    await noSidewaysScroll(s, 'forbidden');
    await assertClean(s, 'forbidden');
  });

  await s.step('a page turned off by a permission explains itself instead of failing', async () => {
    // The notes list asks the server, which refuses (401); the page says notes are off.
    s.expectHttp(401, /^\/api\/v1\/notes\//);
    s.expectHttp(403, /^\/api\/v1\/notes\//);
    await s.goto('/notes');
    await s.idle();
    await waitFor(async () => /not available|turned off|aren.t available|no access/i.test(await page.evaluate(() => document.body.innerText)), { what: 'notes unavailable' });
    await assertClean(s, 'notes off');
    if (adminCalls().length) throw new Error(`admin endpoints called: ${adminCalls().join(', ')}`);
  });

  await s.step('a pending account sees the waiting screen everywhere, admin pages included', async () => {
    await signOut(s);
    paths.length = 0;
    await signInVia(s, '', PAT);
    await page.waitForSelector('[data-testid="pending-screen"]', { visible: true });
    for (const p of ['/admin', '/admin/users', '/c/whatever', '/workspace/models']) {
      await s.goto(p, { waitFor: '[data-testid="pending-screen"]' });
      await s.idle();
    }
    if (adminCalls().length) throw new Error(`admin endpoints called: ${adminCalls().join(', ')}`);
    const others = paths.filter((p) => /^\/api\/v1\/(chats|models|knowledge|notes|tools|prompts|files)/.test(p));
    if (others.length) throw new Error(`a pending account loaded data: ${[...new Set(others)].join(', ')}`);
    await assertClean(s, 'pending');
  });
} catch (e) {
  err = e;
}
if (admin && defaults) await api(BASE, admin, 'POST', '/api/v1/users/default/permissions', defaults).catch(() => {});
await finish(s, err);
