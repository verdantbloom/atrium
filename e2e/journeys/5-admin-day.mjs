// Journey 5, the admin's day: Rosa runs the instance while Una works in her own browser.
//
//  1. The leaderboard ranks the models from the blind comparisons people rated (two duels between arena models).
//  2. Settings reach Una's open browser live: a banner appears, and turning Notes off takes Notes out of her sidebar
//     (and back on, back in).
//  3. The audit log lists what Rosa changed.
//  4. Deactivating Dan ends his sessions: his open page goes back to sign-in with the reason, and he can't sign in.
//  5. The usage dashboards count the day's replies (after the server's first rollup, five minutes after its start:
//     the people's replies are made first thing, so the wait overlaps the rest of the journey).
// Screens: the leaderboard, the banner at Una's, the audit log, the usage overview.
import { axe, finish, launch, noSidewaysScroll, seeder, shots, signIn, sleep, waitFor } from '../lib.mjs';
import { tileValue } from '../telemetry/helpers.js';
import { SHOTS, expectText, expectToast, press } from './lib/journey.js';

const base = process.argv[2];
const started = Date.now();
const s = await launch(base, { tag: 'journey:admin-day', out: SHOTS });
const { page } = s;
let una;
let dan;

/** Flip the switch named `name` inside `scope` to `on` (the element's own click: toasts may cover it). */
async function setSwitch(p, scope, name, on) {
  await waitFor(
    () =>
      p.evaluate(
        (sc, n, want) => {
          const b = [...document.querySelectorAll(`${sc} button[role="switch"]`)].find((x) => (x.getAttribute('aria-label') || x.textContent).trim() === n);
          if (!b) return false;
          if ((b.getAttribute('aria-checked') === 'true') !== want && b.getAttribute('aria-disabled') !== 'true') b.click();
          return (b.getAttribute('aria-checked') === 'true') === want;
        },
        scope,
        name,
        on,
      ),
    { what: `${name} = ${on}` },
  );
}
async function openSection(id) {
  await s.goto(id === 'general' ? '/admin/settings' : `/admin/settings?section=${id}`, { waitFor: `[data-testid="as-panel-${id}"]` });
  await waitFor(() => page.$eval(`[data-testid="as-panel-${id}"]`, (p) => !p.querySelector('[aria-busy="true"], .ui-skeleton')).catch(() => false), { what: `section ${id}` });
  await s.idle();
}
async function saveSection(id) {
  await waitFor(() => page.$eval(`[data-testid="as-${id}-save"]`, (b) => !b.disabled), { what: `${id} has changes` });
  await press(page, `[data-testid="as-${id}-save"]`);
  await expectToast(page, /saved/i);
}

try {
  const seed = await seeder(base);
  await seed.shareModels(['mock', 'mock-reasoner', 'mock-tools']);
  await seed.settings('tasks', { tagsEnabled: false, followUpsEnabled: false });
  for (const [id, cand] of [['duel-a', 'mock'], ['duel-b', 'mock-reasoner'], ['duel-c', 'mock-tools']]) {
    await seed.call('POST', '/api/v1/models', { kind: 'arena', id, name: `Duel ${id.slice(-1).toUpperCase()}`, arena: { candidateModelIds: [cand] } });
  }
  const UNA = await seed.user({ name: 'Una User' });
  const DAN = await seed.user({ name: 'Dan Dawson' });
  // The day's work: blind comparisons rated by Una and Dan (A beats B, B beats C), and a plain chat.
  async function duel(as, models, question, values) {
    const chat = await seed.call('POST', '/api/v1/chats', { models }, as);
    const sent = await seed.call('POST', `/api/v1/chats/${chat.id}/messages`, { parentId: null, content: question, models }, as);
    await seed.waitRun(sent.run.id, as);
    for (const [i, id] of sent.run.messageIds.entries()) await seed.call('PUT', `/api/v1/chats/${chat.id}/messages/${id}/rating`, { value: values[i] }, as);
  }
  await duel(UNA, ['duel-a', 'duel-b'], 'When was the Eddystone lighthouse built?', [1, -1]);
  await duel(DAN, ['duel-b', 'duel-c'], 'Who keeps a lighthouse?', [1, -1]);
  await seed.chat({ title: 'Morning', message: 'Good morning' }, UNA);

  await s.step('Rosa reads the leaderboard', async () => {
    await signIn(s);
    await s.goto('/admin/evaluations', { waitFor: '[data-testid="evaluations-board"]' });
    const rows = await waitFor(
      async () => {
        const r = await page.$$eval('[data-testid="evaluations-board-row"]', (els) => els.map((e) => e.dataset.modelId));
        return r.length === 3 ? r : null;
      },
      { what: 'three ranked models' },
    );
    if (JSON.stringify(rows) !== '["mock","mock-reasoner","mock-tools"]') throw new Error(`ranking ${rows}`);
    await shots(s, SHOTS, 'admin-day-leaderboard', { prepare: () => page.waitForSelector('[data-testid="evaluations-board-row"]', { visible: true }) });
    await axe(s, 'leaderboard');
    await noSidewaysScroll(s, 'leaderboard');
  });

  await s.step('a banner reaches Una\'s open browser live', async () => {
    una = await launch(base, { tag: 'journey:admin-day:una', out: SHOTS });
    await signIn(una, UNA);
    await openSection('banners');
    await press(page, '[data-testid="as-banner-add"]');
    await page.waitForSelector('[data-testid="as-banner-dialog"]', { visible: true });
    await page.select('#as-banner-kind', 'warning');
    await page.type('#as-banner-title', 'Maintenance tonight');
    await page.type('#as-banner-content', 'Atrium is **down** from 22:00 to 23:00.');
    await press(page, '[data-testid="as-banner-save"]');
    await waitFor(async () => !(await page.$('[data-testid="as-banner-dialog"]')), { what: 'banner saved' });
    await una.page.waitForSelector('[data-testid="banners"] [data-testid^="banner-"]', { visible: true });
    await expectText(una.page, /Maintenance tonight/);
    await shots(una, SHOTS, 'admin-day-banner', { prepare: () => una.page.waitForSelector('[data-testid="banners"]', { visible: true }) });
    await axe(una, 'banner');
  });

  await s.step('turning Notes off takes Notes out of Una\'s sidebar live; on again, it is back', async () => {
    const notesRow = '[data-testid="sidebar"] a[href="/notes"]';
    await una.page.waitForSelector(notesRow, { visible: true });
    await openSection('general');
    await setSwitch(page, '[data-testid="as-general-form"]', 'Notes', false);
    await saveSection('general');
    await waitFor(async () => !(await una.page.$(notesRow)), { what: 'Notes gone at Una' });
    await setSwitch(page, '[data-testid="as-general-form"]', 'Notes', true);
    await saveSection('general');
    await una.page.waitForSelector(notesRow, { visible: true, timeout: 15000 });
  });

  await s.step('the audit log lists Rosa\'s changes', async () => {
    await openSection('audit');
    await page.waitForSelector('[data-testid="as-audit-entry"]');
    const actions = await page.$$eval('[data-testid="as-audit-entry"]', (es) => es.map((e) => e.dataset.action));
    if (!actions.includes('settings.changed')) throw new Error(`audit ${actions}`);
    if (!actions.some((a) => /banner/.test(a))) throw new Error(`no banner entry in ${actions}`);
    await shots(s, SHOTS, 'admin-day-audit', { prepare: () => page.waitForSelector('[data-testid="as-audit-entry"]', { visible: true }) });
    await axe(s, 'audit log');
    await noSidewaysScroll(s, 'audit log');
  });

  await s.step('deactivating Dan ends his sessions: his page asks him to sign in again', async () => {
    dan = await launch(base, { tag: 'journey:admin-day:dan', out: SHOTS });
    await signIn(dan, DAN);
    // Once his session is gone, what his page asks the server is refused: expected.
    dan.expectHttp(401, /^\/api\/v1\//);
    await s.goto('/admin/users', { waitFor: '[data-testid="aug-add-user"]' });
    const row = `[data-testid="aug-user-row"][data-email="${DAN.email}"]`;
    await page.waitForSelector(row);
    await press(page, `${row} [data-testid="aug-user-menu"]`);
    await press(page, '[data-testid="aug-action-deactivate"]');
    await press(page, '[data-testid="confirm-dialog-confirm"]');
    await waitFor(() => page.$eval(row, (r) => /Deactivated/.test(r.innerText)), { what: 'deactivated' });
    // His open page learns at once (the realtime socket closes with "session ended").
    await dan.page.waitForSelector('#email', { visible: true, timeout: 20000 });
    await expectText(dan.page, /account has been deactivated|session has ended/i);
    const r = await fetch(`${s.BASE}/api/v1/auth/sign-in`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ email: DAN.email, password: DAN.password, tokenDelivery: 'body' }),
    });
    if (r.status !== 403 || (await r.json()).code !== 'account_deactivated') throw new Error(`sign-in after deactivation: ${r.status}`);
  });

  await s.step('the usage dashboards count the day\'s replies (after the first rollup)', async () => {
    const day = Math.floor(Date.now() / 86400000) * 86400000;
    const q = `from=${encodeURIComponent(new Date(day - 6 * 86400000).toISOString())}&to=${encodeURIComponent(new Date(day + 86400000).toISOString())}`;
    let totals;
    await waitFor(
      async () => {
        totals = (await seed.call('GET', `/api/v1/admin/usage/summary?${q}`)).totals;
        return totals.requests >= 5 && totals.activeUsers >= 2;
      },
      { timeout: Math.max(60000, 7 * 60000 - (Date.now() - started)), interval: 5000, what: 'the first rollup' },
    );
    await s.goto('/admin/usage', { waitFor: '[data-testid="usage-fresh"]' });
    await page.select('[data-testid="usage-range"] select', '7d');
    await s.idle();
    const fmt = (n) => n.toLocaleString('en-US');
    await waitFor(async () => (await tileValue(s, 'tile-requests')) === fmt(totals.requests), { what: 'the requests tile' });
    await shots(s, SHOTS, 'admin-day-usage', {
      prepare: async () => {
        await page.waitForSelector('[data-testid="usage-range"] select', { visible: true });
        await page.select('[data-testid="usage-range"] select', '7d');
        await sleep(500);
      },
    });
    await axe(s, 'usage');
    await noSidewaysScroll(s, 'usage');
  });

  for (const x of [una, dan]) {
    await x.close();
    for (const p of x.problems) s.problems.push({ ...p, step: `${x.tag}: ${p.step}` });
  }
  await finish(s);
} catch (err) {
  for (const x of [una, dan]) {
    if (!x) continue;
    await x.close();
    for (const p of x.problems) s.problems.push({ ...p, step: `${x.tag}: ${p.step}` });
  }
  await finish(s, err);
}
