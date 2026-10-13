// Admin › Settings › General: section tabs, sign-up and role, JWT expiry validation, discard, the unsaved-changes
// prompt, and event webhooks (validation, the server's error, toggle, edit, delete).
import { launch, signIn, shots, axe, noSidewaysScroll, apiToken, finish, waitFor, sleep } from '../lib.mjs';
import { SHOTS, expectText, expectToast, openSection, fill, valueOf, toggleState, setToggle, choose, activate, saveForm, saveRejected, apiWait, scrollTo, apiOf } from './helpers.js';

const base = process.argv[2];
const s = await launch(base, { tag: 'admin-settings:general', out: SHOTS });
const { page } = s;
const P = '[data-testid="as-panel-general"]';
// The server refuses loopback/private webhook URLs and resolves host names, so the test uses a public IP literal.
// Nothing is ever sent to it: the webhook is created switched off, listens only to system.startup.completed (which
// has already happened) and is deleted at the end.
const HOOK = 'http://93.184.215.14/atrium-e2e-hook';
const EVENTS = 'system.startup.completed';

let err;
let before;
let call;
try {
  call = apiOf(base, await apiToken(base));
  before = await call('GET', '/api/v1/auths/admin/config');
  const adminConfig = () => call('GET', '/api/v1/auths/admin/config');

  await s.step('sign in and open Admin › Settings from the sidebar', async () => {
    await signIn(s);
    await s.goto('/admin');
    await page.waitForSelector('[data-testid="frame-tab-settings"]', { visible: true });
    await s.navigating(() => page.click('[data-testid="frame-tab-settings"]'));
    await page.waitForSelector(P, { visible: true });
    await expectText(s, /Server settings/);
    await expectText(s, /Allow sign-ups/);
  });

  await s.step('sections are tabs: arrow keys move between them and the URL follows', async () => {
    await page.focus('#as-tab-general');
    await page.keyboard.press('ArrowRight');
    await page.waitForSelector('[data-testid="as-panel-auth"]', { visible: true });
    if (!page.url().endsWith('/admin/settings?section=auth')) throw new Error(`url ${page.url()}`);
    const focused = await page.evaluate(() => document.activeElement?.id);
    if (focused !== 'as-tab-auth') throw new Error(`focus on ${focused}`);
    await page.keyboard.press('ArrowLeft');
    await page.waitForSelector(P, { visible: true });
    // a direct load of a section works too
    await openSection(s, 'audio');
    await openSection(s, 'general');
  });

  await s.step('sign-ups and the role for new accounts save', async () => {
    const wasOn = await toggleState(s, P, 'Allow sign-ups');
    if (wasOn !== before.ENABLE_SIGNUP) throw new Error('toggle does not show the server value');
    await setToggle(s, P, 'Allow sign-ups', !wasOn);
    await choose(s, P, 'Role for new accounts', 'user');
    await expectText(s, /Unsaved changes/);
    await saveForm(s, 'general');
    const after = await apiWait(adminConfig, (c) => c.ENABLE_SIGNUP === !wasOn && c.DEFAULT_USER_ROLE === 'user', 'saved sign-up + role');
    if (after.JWT_EXPIRES_IN !== before.JWT_EXPIRES_IN) throw new Error('other settings changed');
    // the public config follows (the sign-in page reads it)
    const pub = await (await fetch(`${base}/api/config`)).json();
    if (pub.features.enable_signup !== !wasOn) throw new Error('/api/config did not change');
    await openSection(s, 'general');
    if ((await toggleState(s, P, 'Allow sign-ups')) !== !wasOn) throw new Error('not persisted after reload');
  });

  await s.step('a JWT expiry the server would ignore is caught before saving', async () => {
    await fill(s, '#as-general-jwt_expires_in', '4 weeks');
    await saveRejected(s, 'general', '#as-general-jwt_expires_in', /number and a unit/);
    if ((await adminConfig()).JWT_EXPIRES_IN !== before.JWT_EXPIRES_IN) throw new Error('an invalid value was sent');
    await fill(s, '#as-general-jwt_expires_in', '12h');
    await expectText(s, /Sign-ins last 12 hours\./);
    await saveForm(s, 'general');
    await apiWait(adminConfig, (c) => c.JWT_EXPIRES_IN === '12h', 'JWT saved');
  });

  await s.step('discard puts the server values back', async () => {
    await fill(s, '#as-general-admin_email', 'nobody@');
    await expectText(s, /Unsaved changes/);
    await activate(s, '[data-testid="as-general-discard"]');
    await waitFor(async () => (await valueOf(s, '#as-general-admin_email')) === (before.ADMIN_EMAIL || ''), { what: 'email reset' });
    await expectText(s, /All changes saved/);
  });

  await s.step('leaving a section with unsaved changes asks first', async () => {
    await fill(s, '#as-general-webui_url', 'https://atrium.example.org');
    await page.click('#as-tab-documents');
    await page.waitForSelector('[data-testid="confirm-dialog-confirm"]', { visible: true });
    await expectText(s, /Discard unsaved changes\?/);
    await sleep(250);
    await axe(s, 'leave-dialog');
    await page.keyboard.press('Escape');
    await waitFor(async () => !(await page.$('[data-testid="confirm-dialog-confirm"]')), { what: 'dialog closed' });
    if ((await valueOf(s, '#as-general-webui_url')) !== 'https://atrium.example.org') throw new Error('edit lost on cancel');
    await page.click('#as-tab-documents');
    await activate(s, '[data-testid="confirm-dialog-confirm"]');
    await page.waitForSelector('[data-testid="as-panel-documents"]', { visible: true });
    await openSection(s, 'general');
    if ((await valueOf(s, '#as-general-webui_url')) !== (before.WEBUI_URL || '')) throw new Error('discarded edit was saved');
  });

  /** Open the add dialog and fill it (the phone viewport reloads the page, so screenshots call it again). */
  const openAddDialog = async (events) => {
    await page.waitForSelector('[data-testid="as-webhook-add"]', { visible: true });
    await scrollTo(s, '[data-testid="as-webhook-add"]');
    await activate(s, '[data-testid="as-webhook-add"]');
    await page.waitForSelector('#as-webhook-url', { visible: true });
    await page.type('#as-webhook-name', 'Ops');
    await page.type('#as-webhook-url', HOOK);
    await fill(s, '#as-webhook-events', events);
    await page.click('[data-testid="as-webhook-dialog"] button[role="switch"]');
    await waitFor(() => page.$eval('[data-testid="as-webhook-dialog"] button[role="switch"]', (b) => b.getAttribute('aria-checked') === 'false'), {
      what: 'dialog toggle off',
    });
  };

  await s.step('webhooks: a bad URL is caught here; the server refuses a local URL and an unknown event', async () => {
    await openAddDialog(EVENTS);
    await fill(s, '#as-webhook-url', 'hooks.example');
    await activate(s, '[data-testid="as-webhook-save"]');
    await expectText(s, /Enter a full URL starting with http/);
    s.expectHttp(400, /^\/api\/events\/webhooks$/, 'POST');
    await fill(s, '#as-webhook-url', 'http://127.0.0.1:9/hook');
    await activate(s, '[data-testid="as-webhook-save"]');
    await expectText(s, /The URL you provided is invalid/);
    await fill(s, '#as-webhook-url', HOOK);
    await fill(s, '#as-webhook-events', 'nope');
    await activate(s, '[data-testid="as-webhook-save"]');
    await expectText(s, /Invalid event: nope/);
    await sleep(200);
    await axe(s, 'webhook-dialog');
    if ((await call('GET', '/api/events/webhooks')).length !== 0) throw new Error('a webhook was created');
  });

  await s.step('webhooks: add one (switched off)', async () => {
    await fill(s, '#as-webhook-events', EVENTS);
    await shots(s, SHOTS, 'webhook-dialog', {
      prepare: async () => {
        if (!(await page.$('#as-webhook-url'))) await openAddDialog(EVENTS);
        await sleep(250);
      },
    });
    if (!(await page.$('#as-webhook-url'))) await openAddDialog(EVENTS);
    await activate(s, '[data-testid="as-webhook-save"]');
    await expectToast(s, /Webhook added/);
    await page.waitForSelector('[data-testid="as-webhook-row"]', { visible: true });
    await expectText(s, new RegExp(EVENTS.replace(/\./g, '\\.')));
    const list = await apiWait(() => call('GET', '/api/events/webhooks'), (l) => l.length === 1, 'one webhook');
    if (list[0].url !== HOOK || list[0].name !== 'Ops' || list[0].enabled !== false) throw new Error(JSON.stringify(list[0]));
    if (JSON.stringify(list[0].events) !== JSON.stringify([EVENTS])) throw new Error(JSON.stringify(list[0].events));
  });

  await s.step('webhooks: switch on and off, edit, delete', async () => {
    const sw = '[data-testid="as-webhook-row"] button[role="switch"]';
    const swState = () => page.$eval(sw, (b) => b.getAttribute('aria-checked'));
    await activate(s, sw);
    await expectToast(s, /Webhook turned on/);
    await apiWait(() => call('GET', '/api/events/webhooks'), (l) => l[0]?.enabled === true, 'webhook on');
    await waitFor(async () => (await swState()) === 'true', { what: 'switch shows on' });
    await activate(s, sw);
    await expectToast(s, /Webhook turned off/);
    await apiWait(() => call('GET', '/api/events/webhooks'), (l) => l[0]?.enabled === false, 'webhook off');
    await activate(s, '[data-testid="as-webhook-row"] button[aria-label^="Edit webhook"]');
    await page.waitForSelector('#as-webhook-name', { visible: true });
    if ((await valueOf(s, '#as-webhook-events')) !== EVENTS) throw new Error('edit dialog lost the events');
    await fill(s, '#as-webhook-name', 'Ops alerts');
    await activate(s, '[data-testid="as-webhook-save"]');
    await expectToast(s, /Webhook saved/);
    await apiWait(() => call('GET', '/api/events/webhooks'), (l) => l[0]?.name === 'Ops alerts' && l[0]?.enabled === false, 'renamed');
    await scrollTo(s, '[data-testid="as-webhooks"]');
    await shots(s, SHOTS, 'general-webhooks', { prepare: () => scrollTo(s, '[data-testid="as-webhooks"]') });
    await page.waitForSelector('[data-testid="as-webhook-row"]', { visible: true });
    await activate(s, '[data-testid="as-webhook-row"] button[aria-label^="Delete webhook"]');
    await activate(s, '[data-testid="confirm-dialog-confirm"]');
    await expectToast(s, /Webhook deleted/);
    await apiWait(() => call('GET', '/api/events/webhooks'), (l) => l.length === 0, 'deleted');
    await expectText(s, /No webhooks yet/);
  });

  await s.step('screenshots, accessibility, no sideways scroll', async () => {
    await openSection(s, 'general');
    await shots(s, SHOTS, 'general');
    await openSection(s, 'general');
    await axe(s, 'general');
    await noSidewaysScroll(s, 'general');
    // the save bar with changes, on a phone too
    await fill(s, '#as-general-jwt_expires_in', '30m');
    await shots(s, SHOTS, 'general-unsaved', {
      prepare: async () => {
        if ((await valueOf(s, '#as-general-jwt_expires_in')) !== '30m') await fill(s, '#as-general-jwt_expires_in', '30m');
        await sleep(150);
      },
    });
  });
} catch (e) {
  err = e;
} finally {
  // put the server back as it was (suites share a database in full runs)
  try {
    if (before) await call('POST', '/api/v1/auths/admin/config', before);
    for (const w of (await call('GET', '/api/events/webhooks')) || []) await call('DELETE', `/api/events/webhooks/${w.id}`);
  } catch (e) {
    console.error(`[admin-settings:general] cleanup failed: ${e}`);
  }
}
await finish(s, err);
