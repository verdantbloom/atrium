// A regular user can't reach the admin settings: no sidebar entry, no palette commands, and a direct link explains
// that the page is for admins.
import { launch, signIn, shots, axe, noSidewaysScroll, apiToken, finish } from '../lib.mjs';
import { SHOTS, expectText, apiOf } from './helpers.js';

const base = process.argv[2];
const s = await launch(base, { tag: 'admin-settings:access', out: SHOTS });
const { page } = s;
const ROBIN = { name: 'Robin', email: `robin-as-${Date.now()}@atrium.test`, password: 'robin-pass-1' };

let err;
let call;
let robinId;
try {
  call = apiOf(base, await apiToken(base));
  robinId = (await call('POST', '/api/v1/auths/add', { ...ROBIN, role: 'user' })).id;

  await s.step('sign in as a regular user', () => signIn(s, ROBIN));

  await s.step('no admin settings in the sidebar or the command palette', async () => {
    const hrefs = await page.$$eval('a[href]', (as) => as.map((a) => a.getAttribute('href')));
    if (hrefs.some((h) => h.startsWith('/admin'))) throw new Error(`admin links: ${hrefs.filter((h) => h.startsWith('/admin'))}`);
    await page.keyboard.down('Control');
    await page.keyboard.press('/');
    await page.keyboard.up('Control');
    await page.waitForSelector('[data-testid="command-palette"]', { visible: true });
    await page.keyboard.type('Admin settings');
    await new Promise((r) => setTimeout(r, 300));
    const text = await page.$eval('[data-testid="command-palette"]', (d) => d.innerText);
    if (/Admin settings:/.test(text)) throw new Error('palette offers admin settings to a regular user');
    await page.keyboard.press('Escape');
  });

  await s.step('a direct link says the page is for admins, and loads no settings', async () => {
    const seen = [];
    const onReq = (r) => {
      if (/\/api\/v1\/(auths\/admin|retrieval\/config|configs\/export)/.test(r.url())) seen.push(r.url());
    };
    page.on('request', onReq);
    await s.goto('/admin/settings?section=documents', { waitFor: '[data-testid="sidebar"]' });
    await expectText(s, /Admins only/);
    page.off('request', onReq);
    if (seen.length) throw new Error(`admin endpoints called: ${seen}`);
    await shots(s, SHOTS, 'denied');
    await s.goto('/admin/settings', { waitFor: '[data-testid="sidebar"]' });
    await expectText(s, /Admins only/);
    await axe(s, 'denied');
    await noSidewaysScroll(s, 'denied', [320, 390, 1440]);
  });
} catch (e) {
  err = e;
} finally {
  try {
    if (robinId) await call('DELETE', `/api/v1/users/${robinId}`);
  } catch (e) {
    console.error(`[admin-settings:access] cleanup failed: ${e}`);
  }
}
await finish(s, err);
