// security: permissions in the UI. A normal user and a pending user can't see or reach admin screens and actions
// (no admin request is even made: the server would refuse it, and the run fails on any unexpected 401/403), the
// palette doesn't offer pages a permission turns off, and such a page explains itself. Nothing crashes on the way.
//
//   node e2e/security/4-permissions.mjs http://127.0.0.1:22610
import { axe, finish, launch, noSidewaysScroll, seeder, shots, signOut, sleep, waitFor } from '../lib.mjs';
import { SHOTS, armTraps, assertClean, signInVia } from './lib/sec.mjs';

const BASE = process.argv[2];
const s = await launch(BASE, { tag: 'security-permissions', out: SHOTS });
const { page } = s;

// Endpoints only an admin may call (x-permission: admin in the spec), as path patterns.
const ADMIN_API = [
  /^\/api\/v1\/admin\//,
  /^\/api\/v1\/connections/,
  /^\/api\/v1\/permissions\/defaults/,
  /^\/api\/v1\/scim/,
  /^\/api\/v1\/users\/?$/,
  /^\/api\/v1\/users\/[^/]+\/(chats|sessions|identities)/,
];

const paths = [];
page.on('request', (r) => r.url().startsWith(BASE) && paths.push(new URL(r.url()).pathname));
const adminCalls = () => paths.filter((p) => ADMIN_API.some((re) => re.test(p)));

let seed;
let err;
try {
  seed = await seeder(BASE);
  await seed.shareModels(['mock']);
  const UMA = await seed.user({ name: 'Uma User' });
  const PAT = await seed.user({ name: 'Pat Pending', role: 'pending' });

  await s.step('notes are off for users by default; traps armed', async () => {
    await seed.call('PATCH', '/api/v1/permissions/defaults', { permissions: { 'features.notes': false } });
    await armTraps(page);
  });

  await s.step('a user sees no admin entries in the sidebar, the account menu or the palette', async () => {
    await signInVia(s, '', UMA);
    if (await page.$('[data-testid="sidebar"] a[href^="/admin"]')) throw new Error('admin link in the sidebar');
    if (await page.$('[data-testid="sidebar"] a[href="/notes"]')) throw new Error('Notes in the sidebar without the permission');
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
      await page.$eval('[data-testid="command-palette"] input', (e) => e.select());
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
    for (const p of ['/admin', '/admin/users', '/admin/connections', '/admin/settings', '/admin/usage']) {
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
    await s.goto('/notes');
    await s.idle();
    await waitFor(async () => /Not allowed|aren.t available|not available|turned off/i.test(await page.evaluate(() => document.body.innerText)), { what: 'notes unavailable' });
    if (paths.some((p) => /^\/api\/v1\/notes/.test(p))) throw new Error('the page asked for notes it may not read');
    await assertClean(s, 'notes off');
    if (adminCalls().length) throw new Error(`admin endpoints called: ${adminCalls().join(', ')}`);
  });

  await s.step('a pending account sees the waiting screen everywhere, admin pages included', async () => {
    await signOut(s);
    paths.length = 0;
    await signInVia(s, '', PAT);
    await page.waitForSelector('[data-testid="pending-screen"]', { visible: true });
    for (const p of ['/admin', '/admin/users', '/c/whatever', '/workspace/models', '/notes']) {
      await s.goto(p, { waitFor: '[data-testid="pending-screen"]' });
      await s.idle();
    }
    if (adminCalls().length) throw new Error(`admin endpoints called: ${adminCalls().join(', ')}`);
    const others = paths.filter((p) => /^\/api\/v1\/(chats|models|knowledge-bases|notes|tools|prompts|files|channels|calendars)/.test(p));
    if (others.length) throw new Error(`a pending account loaded data: ${[...new Set(others)].join(', ')}`);
    await assertClean(s, 'pending');
  });
} catch (e) {
  err = e;
}
if (seed) await seed.call('PATCH', '/api/v1/permissions/defaults', { permissions: { 'features.notes': null } }).catch(() => {});
await finish(s, err);
