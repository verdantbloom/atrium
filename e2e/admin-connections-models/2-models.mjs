// Admin › Models on Atrium API v1: every base model with its access, a rename and a reset, on/off, access for
// everyone and for one group, the picker order, default models and the default access, reset all, arena models,
// and live updates from models.changed.
//
//   node e2e/admin-connections-models/2-models.mjs http://127.0.0.1:22460
import { axe, finish, launch, noSidewaysScroll, seeder, shots, signIn, sleep, waitFor } from '../lib.mjs';
import { SHOTS, choose, click, confirm, expectText, expectToast, fill, gone, setSwitch } from '../admin-users-groups/helpers.js';

const P = 'admin-connections-models';
const s = await launch(process.argv[2], { tag: 'admin-models', out: SHOTS });
const { page } = s;
const row = (id) => `[data-testid="${P}-model-row"][data-model-id="${id}"]`;
const rowText = (id) => page.$eval(row(id), (r) => r.innerText);
const dialog = `[data-testid="${P}-model-dialog"]`;

try {
  const seed = await seeder(s.BASE);
  const ann = await seed.user({ name: 'Ann Analyst' });
  const bob = await seed.user({ name: 'Bob Builder' });
  const team = await seed.group({ name: 'Analysts', memberIds: [ann.id] });
  const visible = async (user) => (await seed.call('GET', '/api/v1/models?limit=100', undefined, user)).items.map((m) => m.id);

  await signIn(s);

  await s.step('the list: three base models, admins only by default', async () => {
    await s.goto('/admin/models', { waitFor: row('mock') });
    for (const id of ['mock', 'mock-reasoner', 'mock-tools']) {
      if (!/Admins only \(default\)/.test(await rowText(id))) throw new Error(`${id}: ${await rowText(id)}`);
    }
    if ((await visible(ann)).length) throw new Error('a user sees base models before any access');
    await shots(s, SHOTS, `${P}-models`);
    await axe(s, 'models');
    await noSidewaysScroll(s, 'models');
  });

  await s.step('MODEL-8 access for everyone: the user lists exactly that model', async () => {
    await click(s, `${row('mock')} [data-testid="${P}-model-edit"]`);
    await page.waitForSelector(dialog, { visible: true });
    await setSwitch(s, `[data-testid="${P}-model-access-inherit"]`, 'Use the default access', false);
    await setSwitch(s, `[data-testid="${P}-model-access-everyone"]`, 'Everyone signed in', true);
    await sleep(600);
    await axe(s, 'model dialog');
    await page.screenshot({ path: `${SHOTS}/${P}-model-dialog-1440.png` });
    await click(s, `[data-testid="${P}-model-save"]`);
    await gone(s, dialog);
    await waitFor(async () => /Everyone/.test(await rowText('mock')) && !/default/.test(await rowText('mock')), { what: 'Everyone' });
    const ids = await visible(ann);
    if (JSON.stringify(ids) !== JSON.stringify(['mock'])) throw new Error(`ann sees ${ids}`);
  });

  await s.step('access for one group: its members see the model, others do not', async () => {
    await click(s, `${row('mock-reasoner')} [data-testid="${P}-model-edit"]`);
    await page.waitForSelector(dialog, { visible: true });
    await setSwitch(s, `[data-testid="${P}-model-access-inherit"]`, 'Use the default access', false);
    await fill(s, `${P}-model-access-search`, 'Analy');
    await click(s, `[data-testid="${P}-model-access-results"] [data-testid="${P}-model-access-add"]`);
    await page.waitForSelector(`[data-testid="${P}-model-access-list"] [data-principal="group:${team.id}"]`);
    await click(s, `[data-testid="${P}-model-save"]`);
    await gone(s, dialog);
    await waitFor(async () => /Admins and 1 more/.test(await rowText('mock-reasoner')), { what: 'group access' });
    if (!(await visible(ann)).includes('mock-reasoner')) throw new Error('ann (in the group) does not see it');
    if ((await visible(bob)).includes('mock-reasoner')) throw new Error('bob (not in the group) sees it');
  });

  await s.step('MODEL-6 rename a model, then reset it to the connection\'s values', async () => {
    await click(s, `${row('mock-tools')} [data-testid="${P}-model-edit"]`);
    await page.waitForSelector(dialog, { visible: true });
    await fill(s, `${P}-model-name`, 'Tools model');
    await fill(s, `${P}-model-temperature`, '0.4');
    await click(s, `[data-testid="${P}-model-save"]`);
    await gone(s, dialog);
    await waitFor(async () => /Tools model/.test(await rowText('mock-tools')) && /Changed/.test(await rowText('mock-tools')), { what: 'renamed' });
    const m = await seed.call('GET', '/api/v1/models/mock-tools');
    if (!m.overridden || m.version !== 1 || m.params.temperature !== 0.4) throw new Error(JSON.stringify({ o: m.overridden, v: m.version, p: m.params }));
    await click(s, `${row('mock-tools')} [data-testid="${P}-model-reset"]`);
    await confirm(s);
    await waitFor(async () => !/Changed/.test(await rowText('mock-tools')) && /^mock-tools/.test(await rowText('mock-tools')), { what: 'reset' });
  });

  await s.step('MODEL-9 a model turned off is gone for users; admins still see it', async () => {
    await setSwitch(s, row('mock'), 'Turn mock on', false);
    await expectToast(s, /mock turned off/);
    await waitFor(async () => /Off/.test(await rowText('mock')), { what: 'Off tag' });
    if ((await visible(ann)).includes('mock')) throw new Error('a turned-off model is listed for a user');
    await setSwitch(s, row('mock'), 'Turn mock on', true);
    await waitFor(async () => (await visible(ann)).includes('mock'), { what: 'back on' });
  });

  await s.step('MODEL-12 the picker order', async () => {
    await click(s, `[data-testid="${P}-order-open"]`);
    await page.waitForSelector(`[data-testid="${P}-order-dialog"]`, { visible: true });
    await click(s, `[data-testid="${P}-order-list"] [data-model-id="mock"] [data-testid="${P}-order-down"]`);
    await click(s, `[data-testid="${P}-order-save"]`);
    await gone(s, `[data-testid="${P}-order-dialog"]`);
    await expectToast(s, /Model order saved/);
    const order = (await seed.call('GET', '/api/v1/models?kind=base&sort=position&limit=10&includeHidden=true')).items.map((m) => m.id);
    if (order.indexOf('mock') !== 1) throw new Error(`order ${order}`);
    const st = await seed.call('GET', '/api/v1/admin/settings/models');
    if (st.order[1] !== 'mock') throw new Error(`stored order ${st.order}`);
    await click(s, `[data-testid="${P}-order-open"]`);
    await click(s, `[data-testid="${P}-order-reset"]`);
    await gone(s, `[data-testid="${P}-order-dialog"]`);
    await waitFor(async () => (await seed.call('GET', '/api/v1/admin/settings/models')).order.length === 0, { what: 'connections order' });
  });

  await s.step('default models for new chats, and who may use models by default', async () => {
    await choose(s, `${P}-defaults-add`, 'mock-reasoner');
    await expectToast(s, /Default models saved/);
    await page.waitForSelector(`[data-testid="${P}-defaults-list"] [data-model-id="mock-reasoner"]`);
    if (!/Default/.test(await rowText('mock-reasoner'))) throw new Error('no Default tag');
    const st = await seed.call('GET', '/api/v1/admin/settings/models');
    if (JSON.stringify(st.defaultModelIds) !== '["mock-reasoner"]') throw new Error(`defaults ${st.defaultModelIds}`);
    await choose(s, `${P}-default-access`, 'everyone');
    await expectToast(s, /Default access saved/);
    await waitFor(async () => (await visible(bob)).includes('mock-tools'), { what: 'everyone may use inherited models' });
    await waitFor(async () => /Everyone \(default\)/.test(await rowText('mock-tools')), { what: 'row says so' });
    await choose(s, `${P}-default-access`, 'admins');
    await expectToast(s, /Default access saved/);
  });

  await s.step('live: a change made elsewhere shows up (models.changed)', async () => {
    await seed.call('PATCH', '/api/v1/models/mock-tools', { name: 'Renamed elsewhere' });
    await waitFor(async () => /Renamed elsewhere/.test(await rowText('mock-tools')), { timeout: 10000, what: 'live rename' });
  });

  await s.step('MODEL-13 reset all: no model stays changed', async () => {
    await click(s, `[data-testid="${P}-reset-all"]`);
    await confirm(s);
    await expectToast(s, /Connection models reset/);
    const changed = (await seed.call('GET', '/api/v1/models?kind=base&limit=100&includeHidden=true&includeDisabled=true')).items.filter((m) => m.overridden);
    if (changed.length) throw new Error(`still changed: ${changed.map((m) => m.id)}`);
    await waitFor(async () => /^mock-tools/.test(await rowText('mock-tools')), { what: 'names back' });
    const st = await seed.call('GET', '/api/v1/admin/settings/models');
    if (JSON.stringify(st.defaultModelIds) !== '["mock-reasoner"]') throw new Error('reset all dropped the defaults');
  });

  await s.step('ARENA-3 with the arena on, the built-in arena appears for admins only', async () => {
    await setSwitch(s, `[data-testid="${P}-arena-enabled"]`, 'Arena', true);
    await page.waitForSelector(`[data-testid="${P}-arena-builtin"]`);
    if ((await visible(ann)).includes('arena')) throw new Error('a user sees the built-in arena');
  });

  await s.step('ARENA-1 an arena model of two candidates, for everyone', async () => {
    await click(s, `[data-testid="${P}-arena-add"]`);
    await page.waitForSelector(`[data-testid="${P}-arena-dialog"]`, { visible: true });
    await fill(s, `${P}-arena-name`, 'Blind test');
    const id = await page.$eval(`#${P}-arena-id`, (e) => e.value);
    if (id !== 'blind-test') throw new Error(`id ${id}`);
    await choose(s, `${P}-arena-add-candidate`, 'mock');
    await choose(s, `${P}-arena-add-candidate`, 'mock-reasoner');
    await page.waitForSelector(`[data-testid="${P}-arena-candidates"] [data-model-id="mock-reasoner"]`);
    await sleep(600);
    await axe(s, 'arena dialog');
    await click(s, `[data-testid="${P}-arena-save"]`);
    await gone(s, `[data-testid="${P}-arena-dialog"]`);
    await page.waitForSelector(`[data-testid="${P}-arena-row"][data-arena-id="blind-test"]`);
    await gone(s, `[data-testid="${P}-arena-builtin"]`);
    const a = await seed.call('GET', '/api/v1/models/blind-test');
    if (a.kind !== 'arena' || a.access.everyone !== 'read' || a.arena.builtIn || a.arena.candidateModelIds.length !== 2) throw new Error(JSON.stringify(a.arena));
    if (!(await visible(ann)).includes('blind-test')) throw new Error('a user does not see the arena');
    await shots(s, SHOTS, `${P}-arena`, { prepare: () => page.$eval(`[data-testid="${P}-arena"]`, (e) => e.scrollIntoView()) });
  });

  await s.step('edit and remove the arena model', async () => {
    await click(s, `[data-testid="${P}-arena-row"][data-arena-id="blind-test"] [data-testid="${P}-arena-edit"]`);
    await page.waitForSelector(`[data-testid="${P}-arena-dialog"]`, { visible: true });
    await fill(s, `${P}-arena-name`, 'Blind test 2');
    await click(s, `[data-testid="${P}-arena-save"]`);
    await gone(s, `[data-testid="${P}-arena-dialog"]`);
    await expectText(s, /Blind test 2/);
    await click(s, `[data-testid="${P}-arena-row"][data-arena-id="blind-test"] [data-testid="${P}-arena-remove"]`);
    await confirm(s);
    await gone(s, `[data-testid="${P}-arena-row"][data-arena-id="blind-test"]`);
    await page.waitForSelector(`[data-testid="${P}-arena-builtin"]`);
  });
} catch (e) {
  await finish(s, e);
}
await finish(s);
