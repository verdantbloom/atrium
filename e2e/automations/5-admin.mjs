// Admin › Automations: the limits of everyone's automations (per person, minimum interval, pausing, time limit,
// history), a value pinned by the server environment, a concurrent change; then a user meets the new limits.
// User story: "As an admin, I limit how many automations each person may have and how often they may run."
// Criteria: AUTO-4 (with the minimum raised), AUTO-8.
import { launch, signIn, signOut, shots, axe, noSidewaysScroll, finish, seeder, waitFor, waitPath, retype } from '../lib.mjs';
import { SHOTS, fill, choose, toast, automations } from './helpers.js';

const s = await launch(process.argv[2], { tag: 'automations-admin', out: SHOTS });
const { page } = s;
const value = (k) => page.$eval(`#automations-admin-${k}`, (e) => e.value);

try {
  const seed = await seeder(s.BASE);
  await seed.shareModels();
  const fay = await seed.user({ name: 'Fay Limited' });
  await signIn(s);

  await s.step('the tab shows the limits, with the value the environment sets', async () => {
    await s.goto('/admin/automations', { waitFor: '[data-testid="automations-admin"] #automations-admin-maxPerUser' });
    if ((await page.$eval('[data-testid="automations-admin"] h1', (e) => e.textContent)) !== 'Automations') throw new Error('h1');
    if ((await value('maxPerUser')) !== '20' || (await value('minIntervalMinutes')) !== '15') throw new Error('defaults');
    if ((await value('maxConcurrentRuns')) !== '6') throw new Error('environment value not shown');
    await shots(s, SHOTS, 'automations-admin');
    await axe(s, 'admin tab');
    await noSidewaysScroll(s, 'admin tab');
  });

  // BACKEND-GAP ar-automations-1: atrium-server lists pinned fields with the section in front
  // (`lockedFields: ["automations.maxConcurrentRuns"]`); admin-settings.md (edge cases: "`channelsEnabled` is listed in
  // `lockedFields`") names them inside the section, as the tab reads them. Re-enable when fixed.
  const BACKEND_GAP_AR_AUTOMATIONS_1 = true;
  if (!BACKEND_GAP_AR_AUTOMATIONS_1) {
    await s.step('a value the environment sets is read-only', async () => {
      if (!(await page.$eval('#automations-admin-maxConcurrentRuns', (e) => e.disabled))) throw new Error('not locked');
      if (!/Set by the server environment/.test(await page.$eval('[data-testid="automations-admin"]', (e) => e.textContent))) throw new Error('no hint');
    });
  } else {
    console.error(`[${s.tag}] skipped: "a value the environment sets is read-only" (BACKEND-GAP ar-automations-1)`);
  }

  await s.step('out-of-range values are refused before saving', async () => {
    await retype(s, '#automations-admin-runTimeoutMinutes', '0');
    await page.click('[data-testid="automations-admin-save"]');
    await waitFor(async () => /from 1 to 240/.test(await page.$eval('[data-testid="automations-admin"]', (e) => e.textContent)), { what: 'range error' });
    await retype(s, '#automations-admin-runTimeoutMinutes', '15');
  });

  await s.step('one automation per person, runs at least an hour apart: saved', async () => {
    await retype(s, '#automations-admin-maxPerUser', '1');
    await retype(s, '#automations-admin-minIntervalMinutes', '60');
    await page.click('[data-testid="automations-admin-save"]');
    await toast(s, /Automation limits saved/);
    const st = await seed.call('GET', '/api/v1/admin/settings/automations');
    if (st.maxPerUser !== 1 || st.minIntervalMinutes !== 60 || st.maxConcurrentRuns !== 6 || st.runTimeoutMinutes !== 15) throw new Error(JSON.stringify(st));
  });

  await s.step('a change saved meanwhile by another admin: 412, the tab shows theirs', async () => {
    s.expectHttp(412, /^\/api\/v1\/admin\/settings\/automations$/, 'PATCH');
    await seed.settings('automations', { pauseAfterFailures: 5 });
    await retype(s, '#automations-admin-runRetentionDays', '30');
    await page.click('[data-testid="automations-admin-save"]');
    await page.waitForSelector('[data-testid="automations-admin-error"]', { visible: true });
    await waitFor(async () => (await value('pauseAfterFailures')) === '5', { what: 'their value' });
    if ((await seed.call('GET', '/api/v1/admin/settings/automations')).runRetentionDays !== 90) throw new Error('saved over theirs');
  });

  await s.step('AUTO-4 a user meets the raised minimum: half-hourly is refused, hourly is fine', async () => {
    s.expectHttp(422, /^\/api\/v1\/automations\/schedule-preview$/, 'POST');
    await signOut(s);
    await signIn(s, fay);
    await s.goto('/automations/new', { waitFor: '#automation-preset' });
    await choose(s, '#automation-preset', 'Custom');
    await retype(s, '#automation-rule', 'FREQ=HOURLY;BYMINUTE=0,30');
    await waitFor(async () => /minimum of 60 minutes/.test(await page.$eval('[data-testid="automation-preview"]', (e) => e.textContent)), { what: 'too short' });
    await retype(s, '#automation-rule', 'FREQ=HOURLY');
    await waitFor(async () => /at least 60 minutes apart/.test(await page.$eval('[data-testid="automation-preview"]', (e) => e.textContent)), { what: 'hint' });
  });

  await s.step('AUTO-8 one automation is allowed; the second is refused with the reason', async () => {
    s.expectHttp(409, /^\/api\/v1\/automations$/, 'POST');
    await fill(s, '#automation-name', 'Hourly check');
    await fill(s, '#automation-prompt', 'Anything new?');
    await s.navigating(() => page.click('[data-testid="automation-save"]'));
    await waitPath(s, /^\/automations\/[0-9a-f-]{36}$/);
    await s.goto('/automations/new', { waitFor: '#automation-name' });
    await fill(s, '#automation-name', 'One too many');
    await fill(s, '#automation-prompt', 'Hello');
    await page.click('[data-testid="automation-save"]');
    const text = await waitFor(async () => page.$eval('[data-testid="automation-form-error"]', (e) => e.textContent).catch(() => null), { what: 'limit' });
    if (!/Delete one you no longer need/.test(text)) throw new Error(text);
    if ((await automations(seed, fay)).length !== 1) throw new Error('count');
  });

  await finish(s);
} catch (err) {
  await finish(s, err);
}
