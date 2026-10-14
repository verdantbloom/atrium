// Settings › Notifications on Atrium API v1: the per-kind switches (defaults, one switch at a time, in-app off stops
// new ones) and the personal webhook (refused addresses, the secret shown once, save again, a new secret, remove),
// offered only with the feature `user_webhooks` and the permission `features.webhooks`.
//
// "Send test" is not clicked here: a personal webhook reaches public addresses only (rule 9, whatever
// ATRIUM_ALLOW_LOCAL_FETCH says), so a test delivery would leave this machine. The saved address is in the IPv6
// discard prefix (100::/64, RFC 6666) and deliveries stay off, so nothing is ever sent to it.
//
//   node e2e/notifications/2-preferences.mjs http://127.0.0.1:22570
import { axe, finish, launch, noSidewaysScroll, retype, seeder, shots, signIn, signOut, sleep, waitFor } from '../lib.mjs';
import { SHOTS, badge } from './helpers.js';

const s = await launch(process.argv[2], { tag: 'notifications-preferences', out: SHOTS });
const { page } = s;
const HOOK = 'https://[100::1]/atrium-hook';

const toggle = (sel) => page.$eval(`${sel} [role="switch"]`, (el) => ({ on: el.getAttribute('aria-checked') === 'true', disabled: el.getAttribute('aria-disabled') === 'true' }));
const fieldError = () => page.$eval('[data-testid="webhook-url"] .ui-field-error', (el) => el.textContent).catch(() => null);

// No webhook yet: `GET /me/webhook` answers 404 (notifications.md, edge cases) and the section offers to set one.
s.expectHttp(404, /^\/api\/v1\/me\/webhook$/, 'GET');

try {
  const seed = await seeder(s.BASE);
  await seed.settings('general', { userWebhooksEnabled: true });
  const ann = await seed.user({ name: 'Ann Hook' });
  const bob = await seed.user({ name: 'Bob Plain' });
  await seed.group({ name: 'Webhook users', memberIds: [ann.id], permissions: { 'features.webhooks': true } });
  const asAnn = (method, p, body) => seed.call(method, p, body, ann);

  await signIn(s, ann);
  await s.goto('/settings/notifications', { waitFor: '[data-testid="pref-share"]' });
  await s.idle();

  await s.step('NOTIF-15: a new user sees the default switches', async () => {
    const want = {
      reply_completed: [true, true],
      share: [true, false],
      calendar_reminder: [true, true],
      automation_completed: [true, true],
      automation_failed: [true, true],
      webhook_disabled: [true, false],
    };
    for (const [kind, [inApp, webhook]] of Object.entries(want)) {
      const a = await toggle(`[data-testid="pref-${kind}-inapp"]`);
      const w = await toggle(`[data-testid="pref-${kind}-webhook"]`);
      if (a.on !== inApp || w.on !== webhook) throw new Error(`${kind}: ${JSON.stringify([a, w])}`);
    }
    if (!(await toggle('[data-testid="pref-webhook_disabled-webhook"]')).disabled) throw new Error('webhook_disabled can be forwarded');
    // Channels are off on this server, and system notices are for admins.
    for (const hidden of ['mention', 'channel_reply', 'system']) if (await page.$(`[data-testid="pref-${hidden}"]`)) throw new Error(`${hidden} shown`);
    if ((await asAnn('GET', '/api/v1/me/notification-preferences')).updatedAt !== null) throw new Error('already changed');
  });

  await s.step('NOTIF-16: one switch changes only that switch', async () => {
    const before = await asAnn('GET', '/api/v1/me/notification-preferences');
    await page.click('[data-testid="pref-reply_completed-webhook"] [role="switch"]');
    await waitFor(async () => (await asAnn('GET', '/api/v1/me/notification-preferences')).replyCompleted.webhook === false, { what: 'saved' });
    const after = await asAnn('GET', '/api/v1/me/notification-preferences');
    if (!after.replyCompleted.inApp || after.updatedAt === null) throw new Error(JSON.stringify(after.replyCompleted));
    for (const k of ['mention', 'channelReply', 'share', 'calendarReminder', 'automationCompleted', 'automationFailed', 'webhookDisabled', 'system']) {
      if (JSON.stringify(after[k]) !== JSON.stringify(before[k])) throw new Error(`${k} changed`);
    }
  });

  await s.step('NOTIF-18: with shares off in the app, a share makes no notification; on again, it does', async () => {
    await page.click('[data-testid="pref-share-inapp"] [role="switch"]');
    await waitFor(async () => (await asAnn('GET', '/api/v1/me/notification-preferences')).share.inApp === false, { what: 'saved' });
    const since = Date.now();
    const p1 = await seed.prompt({ name: 'Quiet prompt' });
    await seed.call('PATCH', `/api/v1/prompts/${p1.id}`, { access: { everyone: 'none', grants: [{ principalType: 'user', principalId: ann.id, level: 'read' }] } });
    await sleep(1500);
    if ((await asAnn('GET', '/api/v1/notifications')).items.length !== 0) throw new Error('a notification was stored');
    if (s.frames.some((f) => f.at >= since && f.event === 'notification.created')) throw new Error('notification.created arrived');
    if ((await badge(s)) !== null) throw new Error('badge shown');
    await page.click('[data-testid="pref-share-inapp"] [role="switch"]');
    await waitFor(async () => (await asAnn('GET', '/api/v1/me/notification-preferences')).share.inApp === true, { what: 'saved' });
    const p2 = await seed.prompt({ name: 'Loud prompt' });
    await seed.call('PATCH', `/api/v1/prompts/${p2.id}`, { access: { everyone: 'none', grants: [{ principalType: 'user', principalId: ann.id, level: 'read' }] } });
    await waitFor(async () => (await badge(s)) === '1', { what: 'badge 1' });
  });

  await s.step('NOTIF-20: local and metadata addresses are refused on the field; bad URLs never leave the page', async () => {
    await page.waitForSelector('[data-testid="webhook-section"] #notifications-webhook-url');
    s.expectHttp(422, /^\/api\/v1\/me\/webhook$/, 'PUT');
    for (const url of ['http://127.0.0.1:22579/hook', 'http://169.254.169.254/latest']) {
      await retype(s, '#notifications-webhook-url', url);
      await page.click('[data-testid="webhook-save"]');
      await waitFor(async () => /public addresses/.test((await fieldError()) || ''), { what: `refused ${url}` });
    }
    await retype(s, '#notifications-webhook-url', 'https://user:pw@hooks.example.com/');
    await page.click('[data-testid="webhook-save"]');
    await waitFor(async () => /user name and password/.test((await fieldError()) || ''), { what: 'user info refused locally' });
    let missing = false;
    try {
      await asAnn('GET', '/api/v1/me/webhook');
    } catch (e) {
      missing = e.status === 404;
    }
    if (!missing) throw new Error('a webhook was stored');
  });

  let firstSecret;
  await s.step('NOTIF-19: setting the webhook shows the secret once; saving again keeps it hidden', async () => {
    await retype(s, '#notifications-webhook-url', HOOK);
    // Deliveries off: this address is never contacted.
    await page.click('[data-testid="webhook-enabled"] [role="switch"]');
    await page.click('[data-testid="webhook-save"]');
    await page.waitForSelector('[data-testid="webhook-secret-value"]', { visible: true });
    firstSecret = await page.$eval('[data-testid="webhook-secret-value"]', (el) => el.textContent);
    if (!/^whsec_[A-Za-z0-9+/=]{40,}$/.test(firstSecret)) throw new Error(`secret ${firstSecret}`);
    const stored = await asAnn('GET', '/api/v1/me/webhook');
    if (stored.secret !== null || stored.enabled !== false || stored.url !== HOOK) throw new Error(JSON.stringify(stored));
    if (!/Paused/.test(await page.$eval('[data-testid="webhook-status"]', (el) => el.textContent))) throw new Error('status');
    await axe(s, 'preferences with secret');
    await shots(s, SHOTS, 'notifications-settings', {
      prepare: async () => {
        // The phone viewport reloads the page: the secret is gone then (shown once), as it should be.
        await page.waitForSelector('[data-testid="pref-share"]', { visible: true });
      },
    });
    await noSidewaysScroll(s, 'preferences');
    if (await page.$('[data-testid="webhook-secret-value"]')) throw new Error('the secret came back after a reload');
    await retype(s, '#notifications-webhook-url', `${HOOK}/v2`);
    await page.click('[data-testid="webhook-save"]');
    await waitFor(async () => (await asAnn('GET', '/api/v1/me/webhook')).url === `${HOOK}/v2`, { what: 'saved again' });
    if (await page.$('[data-testid="webhook-secret-value"]')) throw new Error('secret shown after a replace');
  });

  await s.step('NOTIF-26: a new secret is shown once and differs from the first', async () => {
    await page.click('[data-testid="webhook-rotate"]');
    await page.waitForSelector('[data-testid="confirm-dialog-confirm"]', { visible: true });
    await page.click('[data-testid="confirm-dialog-confirm"]');
    await page.waitForSelector('[data-testid="webhook-secret-value"]', { visible: true });
    const second = await page.$eval('[data-testid="webhook-secret-value"]', (el) => el.textContent);
    if (!second.startsWith('whsec_') || second === firstSecret) throw new Error('same secret');
    await page.click('[data-testid="webhook-secret-done"]');
    await waitFor(async () => !(await page.$('[data-testid="webhook-secret"]')), { what: 'secret hidden' });
  });

  await s.step('remove: the webhook is gone and the form is empty', async () => {
    await page.click('[data-testid="webhook-remove"]');
    await page.waitForSelector('[data-testid="confirm-dialog-confirm"]', { visible: true });
    await page.click('[data-testid="confirm-dialog-confirm"]');
    await waitFor(async () => (await page.$eval('#notifications-webhook-url', (el) => el.value)) === '', { what: 'empty form' });
    if (await page.$('[data-testid="webhook-rotate"]')) throw new Error('still offers a new secret');
    let gone = false;
    try {
      await asAnn('GET', '/api/v1/me/webhook');
    } catch (e) {
      gone = e.status === 404;
    }
    if (!gone) throw new Error('still stored');
  });

  await s.step('NOTIF-27: without features.webhooks the webhook is not offered (403 permission_denied)', async () => {
    await signOut(s);
    await signIn(s, bob);
    await s.goto('/settings/notifications', { waitFor: '[data-testid="pref-share"]' });
    await page.waitForSelector('[data-testid="webhook-not-allowed"]', { visible: true });
    if (await page.$('[data-testid="pref-share-webhook"]')) throw new Error('webhook column shown');
    if (await page.$('[data-testid="webhook-section"]')) throw new Error('webhook section shown');
    try {
      await seed.call('GET', '/api/v1/me/webhook', undefined, bob);
      throw new Error('no 403');
    } catch (e) {
      if (e.status !== 403 || e.code !== 'permission_denied') throw e;
    }
  });

  await s.step('NOTIF-27: with user webhooks off for the instance nothing about them shows (403 feature_disabled)', async () => {
    await seed.settings('general', { userWebhooksEnabled: false });
    await signOut(s);
    await signIn(s, ann);
    await s.goto('/settings/notifications', { waitFor: '[data-testid="pref-share"]' });
    await s.idle();
    for (const sel of ['[data-testid="pref-share-webhook"]', '[data-testid="webhook-section"]', '[data-testid="webhook-not-allowed"]']) {
      if (await page.$(sel)) throw new Error(`${sel} shown`);
    }
    try {
      await asAnn('GET', '/api/v1/me/webhook');
      throw new Error('no 403');
    } catch (e) {
      if (e.status !== 403 || e.code !== 'feature_disabled') throw e;
    }
    await shots(s, SHOTS, 'notifications-settings-no-webhook');
  });
} catch (err) {
  await finish(s, err);
}
await finish(s);
