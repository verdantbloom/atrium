// Automations and people: tool servers and knowledge bases in the editor, a tool server that stops being readable
// (refused when saved, left out of runs with a warning), the per-user limit, a model the owner loses (failed runs,
// paused after three, notified), other users (404), the permission and the instance feature.
// Criteria: AUTO-6, AUTO-8, AUTO-10, AUTO-11, AUTO-21, AUTO-23, AUTO-24.
import { launch, signIn, signOut, shots, axe, noSidewaysScroll, finish, seeder, waitFor, waitPath } from '../lib.mjs';
import { SHOTS, fill, toast, automations, runRowStatuses } from './helpers.js';

const s = await launch(process.argv[2], { tag: 'automations-people', out: SHOTS });
const { page } = s;

/** Tick or untick the entry `name` of a pick list (`automation-tools`, `automation-knowledge`). */
async function pick(list, name) {
  const ok = await page.$$eval(
    `[data-testid="${list}"] li`,
    (lis, n) => {
      const li = lis.find((x) => x.querySelector('.automations-pick-name')?.textContent === n);
      li?.querySelector('input').click();
      return !!li;
    },
    name,
  );
  if (!ok) throw new Error(`${name} not in ${list}`);
}

const fieldError = (sel) => page.$eval(`${sel} .ui-field-error`, (e) => e.textContent).catch(() => null);

try {
  const seed = await seeder(s.BASE);
  await seed.shareModels();
  const weather = await seed.call('POST', '/api/v1/tool-servers', {
    name: 'Weather',
    kind: 'openapi',
    config: { baseUrl: `http://127.0.0.1:${Number(new URL(s.BASE).port) + 9}/api`, local: false, auth: { type: 'none' } },
    access: { everyone: 'read', grants: [] },
  });
  await seed.call('POST', '/api/v1/knowledge-bases', { name: 'Handbook', description: 'The team handbook', access: { everyone: 'read', grants: [] } });
  const cy = await seed.user({ name: 'Cy Owner' });
  const dee = await seed.user({ name: 'Dee Other' });
  const revokeWeather = () => seed.call('PATCH', `/api/v1/tool-servers/${weather.id}`, { access: { everyone: 'none', grants: [] } });

  await signIn(s, cy);

  await s.step('pick a tool server and a knowledge base the owner can read; save', async () => {
    await s.goto('/automations/new', { waitFor: '[data-testid="automation-tools"] input' });
    await fill(s, '#automation-name', 'Forecast');
    await fill(s, '#automation-prompt', 'What is the weather on {{CURRENT_WEEKDAY}}?');
    await pick('automation-tools', 'Weather');
    await pick('automation-knowledge', 'Handbook');
    await s.navigating(() => page.click('[data-testid="automation-save"]'));
    await waitPath(s, /^\/automations\/[0-9a-f-]{36}$/).catch(async (e) => {
      // Say why the editor stayed: its form and field errors, if any.
      const said = await page.$$eval('[role="alert"], .ui-field-error', (els) => els.map((x) => x.textContent.trim()).filter(Boolean)).catch(() => []);
      throw new Error(`${e.message}; the editor says: ${JSON.stringify(said)}`);
    });
    await waitFor(async () => /1 tool server, 1 knowledge base/.test(await page.$eval('.automations-facts', (e) => e.textContent).catch(() => '')), { what: 'uses' });
    const [a] = await automations(seed, cy);
    if (a.toolIds[0] !== weather.id || a.knowledgeIds.length !== 1) throw new Error(JSON.stringify(a));
    s.forecast = a;
  });

  await s.step('AUTO-6 a tool server that stops being readable while editing: refused on the field, then saved without it', async () => {
    s.expectHttp(422, /^\/api\/v1\/automations$/, 'POST');
    await s.goto('/automations/new', { waitFor: '[data-testid="automation-tools"] input' });
    await fill(s, '#automation-name', 'Second');
    await fill(s, '#automation-prompt', 'Hello');
    await pick('automation-tools', 'Weather');
    await revokeWeather();
    await page.click('[data-testid="automation-save"]');
    await waitFor(async () => (await fieldError('[data-testid="automation-tools"]')) === "A tool server isn't available to you anymore. Remove it.", { what: 'tools error' });
    await pick('automation-tools', 'Weather');
    await s.navigating(() => page.click('[data-testid="automation-save"]'));
    await waitPath(s, /^\/automations\/[0-9a-f-]{36}$/);
    if ((await automations(seed, cy)).length !== 2) throw new Error('not saved');
  });

  await s.step('the editor lists a stored tool server the owner can no longer read as unavailable', async () => {
    await s.goto(`/automations/${s.forecast.id}/edit`, { waitFor: '[data-testid="automation-tools"]' });
    await waitFor(async () => (await page.$$eval('[data-testid="automation-tools"] .automations-pick-item--missing input:checked', (e) => e.length)) === 1, { what: 'missing item' });
    const names = await page.$$eval('[data-testid="automation-tools"] .automations-pick-name', (els) => els.map((e) => e.textContent));
    if (names.includes('Weather') || !names.includes('Not available to you anymore')) throw new Error(JSON.stringify(names));
  });

  await s.step('AUTO-23 a run leaves the unreadable tool server out, says so, and still succeeds', async () => {
    await s.goto(`/automations/${s.forecast.id}`, { waitFor: '[data-testid="automation-run-now"]' });
    await page.click('[data-testid="automation-run-now"]');
    await waitFor(async () => (await runRowStatuses(s))[0] === 'succeeded', { what: 'succeeded', timeout: 60000 });
    const row = await page.$eval('[data-testid="automation-run-row"]', (e) => e.textContent);
    if (!/Left out/.test(row) || !/no longer available/.test(row)) throw new Error(row);
    const [r] = (await seed.call('GET', `/api/v1/automations/${s.forecast.id}/runs`, undefined, cy)).items;
    if (r.warnings[0]?.code !== 'automations.tool_unavailable') throw new Error(JSON.stringify(r.warnings));
  });

  await s.step('AUTO-8 the per-user limit: one more is refused with the reason', async () => {
    s.expectHttp(409, /^\/api\/v1\/automations$/, 'POST');
    await seed.settings('automations', { maxPerUser: 2 });
    await s.goto('/automations/new', { waitFor: '#automation-name' });
    await fill(s, '#automation-name', 'Third');
    await fill(s, '#automation-prompt', 'Hello');
    await page.click('[data-testid="automation-save"]');
    const text = await waitFor(async () => page.$eval('[data-testid="automation-form-error"]', (e) => e.textContent).catch(() => null), { what: 'limit error' });
    if (!/Delete one you no longer need/.test(text)) throw new Error(text);
    if ((await automations(seed, cy)).length !== 2) throw new Error('created anyway');
    await shots(s, SHOTS, 'automations-limit', {
      prepare: async () => {
        await page.waitForSelector('#automation-name', { visible: true });
        await fill(s, '#automation-name', 'Third');
        await fill(s, '#automation-prompt', 'Hello');
        await page.click('[data-testid="automation-save"]');
        await page.waitForSelector('[data-testid="automation-form-error"]', { visible: true });
        await page.$eval('[data-testid="automation-form-error"]', (e) => e.scrollIntoView({ block: 'center' }));
      },
    });
  });

  await s.step('AUTO-21 the owner loses the model: runs fail with the reason; after three the automation is paused and the owner told', async () => {
    await seed.call('PATCH', '/api/v1/models/mock', { access: { everyone: 'none', grants: [] } });
    await s.goto(`/automations/${s.forecast.id}`, { waitFor: '[data-testid="automation-run-now"]' });
    for (let i = 1; i <= 3; i++) {
      await waitFor(async () => !(await page.$eval('[data-testid="automation-run-now"]', (e) => e.disabled)), { what: 'run now enabled' });
      await page.click('[data-testid="automation-run-now"]');
      await waitFor(async () => (await runRowStatuses(s)).filter((x) => x === 'failed').length === i, { what: `failed run ${i}`, timeout: 30000 });
    }
    const err = await page.$eval('[data-testid="automation-run-error"]', (e) => e.textContent);
    if (err !== "The model isn't available to you anymore. (automations.model_unavailable)") throw new Error(err);
    await waitFor(async () => (await page.$eval('[data-testid="automation-state"]', (e) => e.textContent)) === 'Paused', { what: 'paused' });
    const notice = await page.$eval('[data-testid="automation-paused"]', (e) => e.textContent);
    if (!/Paused after 3 failed runs in a row/.test(notice)) throw new Error(notice);
    const a = (await automations(seed, cy)).find((x) => x.id === s.forecast.id);
    if (a.enabled || a.pausedReason !== 'consecutive_failures' || a.consecutiveFailures !== 3 || a.nextRunAt !== null) throw new Error(JSON.stringify(a));
    const n = (await seed.call('GET', '/api/v1/notifications', undefined, cy)).items.find((x) => x.kind === 'automation_failed' && x.title === 'Automation paused: Forecast');
    if (!n) throw new Error('no pause notification');
    await shots(s, SHOTS, 'automations-paused');
    await axe(s, 'paused');
    await noSidewaysScroll(s, 'paused');
  });

  await s.step('AUTO-24 model back, turned on again: the pause and the failures are cleared; a good run keeps them at 0', async () => {
    await seed.shareModels(['mock']);
    await page.click('[data-testid="automation-detail"] [role="switch"]');
    await toast(s, /Forecast is on/);
    await waitFor(async () => (await page.$eval('[data-testid="automation-state"]', (e) => e.textContent)) === 'On', { what: 'on' });
    if (await page.$('[data-testid="automation-paused"]')) throw new Error('pause notice still shown');
    let a = (await automations(seed, cy)).find((x) => x.id === s.forecast.id);
    if (!a.enabled || a.pausedReason !== null || a.consecutiveFailures !== 0 || !a.nextRunAt) throw new Error(JSON.stringify(a));
    await page.click('[data-testid="automation-run-now"]');
    await waitFor(async () => (await runRowStatuses(s))[0] === 'succeeded', { what: 'good run', timeout: 60000 });
    a = (await automations(seed, cy)).find((x) => x.id === s.forecast.id);
    if (a.consecutiveFailures !== 0 || a.lastRunStatus !== 'succeeded') throw new Error(JSON.stringify(a));
  });

  await s.step('AUTO-10 another user (and the admin) get 404 for it: the page says it is not there', async () => {
    s.expectHttp(404, new RegExp(`^/api/v1/automations/${s.forecast.id}$`), 'GET');
    await signOut(s);
    await signIn(s, dee);
    await s.goto(`/automations/${s.forecast.id}`, { waitFor: '.ui-empty' });
    if ((await page.$eval('h1', (e) => e.textContent)) !== 'Automation not found') throw new Error('not the not-found page');
    for (const p of ['', '/runs']) {
      let status = 0;
      try {
        await seed.call('GET', `/api/v1/automations/${s.forecast.id}${p}`);
      } catch (e) {
        status = e.status;
      }
      if (status !== 404) throw new Error(`admin got ${status} for ${p}`);
    }
    await s.goto('/automations', { waitFor: '[data-testid="automations-page"] .ui-empty' });
    await shots(s, SHOTS, 'automations-not-found-and-empty');
  });

  await s.step('without features.automations: no sidebar entry, the pages are not allowed', async () => {
    await seed.call('PUT', '/api/v1/permissions/defaults', { permissions: { 'features.automations': false } });
    await s.goto('/', { waitFor: '[data-testid="sidebar"]' });
    await page.waitForSelector('[data-testid="sidebar"] a[href="/notes"]', { visible: true });
    if (await page.$('[data-testid="sidebar"] a[href="/automations"]')) throw new Error('entry shown');
    await s.goto('/automations', { waitFor: '.ui-empty' });
    if (await page.$('[data-testid="automations-page"]')) throw new Error('page shown');
    await seed.call('PUT', '/api/v1/permissions/defaults', { permissions: {} });
  });

  await s.step('AUTO-11 with the feature off: no sidebar entry, the address is not found', async () => {
    await seed.settings('general', { automationsEnabled: false });
    await s.goto('/', { waitFor: '[data-testid="sidebar"]' });
    await page.waitForSelector('[data-testid="sidebar"] a[href="/notes"]', { visible: true });
    if (await page.$('[data-testid="sidebar"] a[href="/automations"]')) throw new Error('entry shown');
    await s.goto('/automations/new', { waitFor: '.ui-empty' });
    if ((await page.$eval('h1', (e) => e.textContent)) !== 'Page not found') throw new Error('not 404');
    await seed.settings('general', { automationsEnabled: true });
    await s.goto('/', { waitFor: '[data-testid="sidebar"] a[href="/automations"]' });
  });

  await finish(s);
} catch (err) {
  await finish(s, err);
}
