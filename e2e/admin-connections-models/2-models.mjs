// Admin › Models: the connection models; rename, describe and hide one; turn one off and on; share with everyone
// and with one person (checked with that person's token); the picker's order; default models for new chats; search
// and filters; reset one and reset all; arena models (add, edit, turn the arena off and on, remove). Every change shows
// up in the chat's model picker without a reload.
import { launch, signIn, shots, axe, noSidewaysScroll, apiToken, api, finish, waitFor, sleep } from '../lib.mjs';
import {
  SHOTS, tid, expectText, expectToast, fill, press, switchOn, flip, dialog, dialogClosed, confirm, openModels, pickerIds,
  modelRow, rowAttrs, apiModelIds, ensureUser, ULA, settled,
} from './helpers.js';

const base = process.argv[2];
const s = await launch(base, { tag: 'admin-models', out: SHOTS });
const { page } = s;
const FILTER = '.admin-connections-models-filter select';
const rowText = (id) => page.$eval(modelRow(id), (e) => e.innerText);

let err;
let token;
let configBefore;
let arenaBefore;
try {
  token = await apiToken(base);
  configBefore = await api(base, token, 'GET', '/api/v1/configs/models');
  arenaBefore = await api(base, token, 'GET', '/api/v1/evaluations/config');
  const ula = await ensureUser(base, token, ULA);
  const ulaToken = await apiToken(base, ULA);

  await s.step('sign in', () => signIn(s));

  await s.step('the page lists every connection model', async () => {
    await openModels(s);
    const ids = await rowAttrs(s, 'model-row', 'data-model-id');
    for (const id of ['mock', 'mock-reasoner', 'mock-tools']) if (!ids.includes(id)) throw new Error(`rows ${ids}`);
    if (!/Admins only/.test(await rowText('mock'))) throw new Error('access summary');
    await expectText(s, /No arena models of your own/);
    await expectText(s, /None: new chats start with the first model of the picker/);
    await shots(s, SHOTS, 'models');
    await axe(s, 'models');
    await noSidewaysScroll(s, 'models');
  });

  await s.step('rename, describe and hide a model', async () => {
    await page.click(`${modelRow('mock-tools')} ${tid('model-edit')}`);
    await dialog(s, 'model-dialog');
    if ((await page.evaluate(() => document.activeElement?.id)) !== 'admin-connections-models-model-name') throw new Error('focus not on the name');
    await fill(s, '#admin-connections-models-model-name', 'Tool runner');
    await page.type('#admin-connections-models-model-desc', 'Calls tools when it needs to.');
    await flip(s, tid('model-visible'));
    await shots(s, SHOTS, 'model-dialog', {
      prepare: async () => {
        if (await page.$(tid('model-dialog'))) return;
        await page.waitForSelector(`${modelRow('mock-tools')} ${tid('model-edit')}`, { visible: true });
        await settled(s);
        await page.click(`${modelRow('mock-tools')} ${tid('model-edit')}`);
        await dialog(s, 'model-dialog');
        await fill(s, '#admin-connections-models-model-name', 'Tool runner');
        await page.type('#admin-connections-models-model-desc', 'Calls tools when it needs to.');
        await flip(s, tid('model-visible'));
      },
    });
    await axe(s, 'model-dialog');
    if (!(await page.$(tid('model-dialog')))) {
      await page.click(`${modelRow('mock-tools')} ${tid('model-edit')}`);
      await dialog(s, 'model-dialog');
      await fill(s, '#admin-connections-models-model-name', 'Tool runner');
      await page.type('#admin-connections-models-model-desc', 'Calls tools when it needs to.');
      await flip(s, tid('model-visible'));
    }
    await press(s, tid('model-save'));
    await dialogClosed(s, 'model-dialog');
    await expectToast(s, /Tool runner saved/);
    await waitFor(async () => /Tool runner[\s\S]*Hidden[\s\S]*mock-tools[\s\S]*Calls tools/.test(await rowText('mock-tools')), { what: 'row updated' });
    const row = (await api(base, token, 'GET', '/api/v1/models/base')).find((m) => m.id === 'mock-tools');
    if (!row || row.name !== 'Tool runner' || row.meta.hidden !== true || row.meta.description !== 'Calls tools when it needs to.' || row.base_model_id !== null) throw new Error(`row ${JSON.stringify(row)}`);
    const listed = (await api(base, token, 'GET', '/api/models')).data.find((m) => m.id === 'mock-tools');
    if (listed?.name !== 'Tool runner') throw new Error(`api/models ${JSON.stringify(listed)}`);
    const ids = await pickerIds(s);
    if (ids.includes('mock-tools') || !ids.includes('mock')) throw new Error(`picker ${ids}`);
  });

  await s.step('turn a model off and on', async () => {
    await openModels(s);
    await flip(s, modelRow('mock-reasoner'));
    await expectToast(s, /mock-reasoner turned off/);
    await waitFor(async () => /Off/.test(await rowText('mock-reasoner')), { what: 'Off tag' });
    if ((await apiModelIds(base, token)).includes('mock-reasoner')) throw new Error('still offered');
    let ids = await pickerIds(s);
    if (ids.includes('mock-reasoner')) throw new Error(`picker ${ids}`);
    await openModels(s);
    await page.select(FILTER, 'Off');
    await waitFor(async () => (await rowAttrs(s, 'model-row', 'data-model-id')).join() === 'mock-reasoner', { what: 'off filter' });
    await page.select(FILTER, 'All');
    await flip(s, modelRow('mock-reasoner'));
    await waitFor(async () => (await apiModelIds(base, token)).includes('mock-reasoner'), { what: 'back on' });
    ids = await pickerIds(s);
    if (!ids.includes('mock-reasoner')) throw new Error(`picker ${ids}`);
  });

  await s.step('share a model with everyone and another with one person', async () => {
    if ((await apiModelIds(base, ulaToken)).length) throw new Error('the user already sees models');
    await openModels(s);
    await page.click(`${modelRow('mock')} ${tid('model-edit')}`);
    await dialog(s, 'model-dialog');
    await flip(s, tid('access-everyone'));
    await press(s, tid('model-save'));
    await dialogClosed(s, 'model-dialog');
    await waitFor(async () => /Everyone/.test(await rowText('mock')), { what: 'Everyone' });

    await page.click(`${modelRow('mock-reasoner')} ${tid('model-edit')}`);
    await dialog(s, 'model-dialog');
    await page.type('#admin-connections-models-access-search', 'Ula');
    await page.waitForSelector(tid('access-results'), { visible: true });
    await page.click(tid('access-add'));
    await waitFor(async () => /Ula Tester/.test(await page.$eval(tid('access-list'), (e) => e.innerText)), { what: 'person listed' });
    await shots(s, SHOTS, 'model-access', {
      prepare: async () => {
        if (await page.$(tid('model-dialog'))) return;
        await page.waitForSelector(`${modelRow('mock-reasoner')} ${tid('model-edit')}`, { visible: true });
        await settled(s);
        await page.click(`${modelRow('mock-reasoner')} ${tid('model-edit')}`);
        await dialog(s, 'model-dialog');
        await page.type('#admin-connections-models-access-search', 'Ula');
        await page.waitForSelector(tid('access-results'), { visible: true });
        await page.click(tid('access-add'));
        await page.waitForSelector(tid('access-list'), { visible: true });
        await page.$eval(tid('access-list'), (e) => e.scrollIntoView({ block: 'center' }));
        await sleep(200);
      },
    });
    await axe(s, 'model-access');
    if (!(await page.$(tid('model-dialog')))) {
      await page.click(`${modelRow('mock-reasoner')} ${tid('model-edit')}`);
      await dialog(s, 'model-dialog');
      await page.type('#admin-connections-models-access-search', 'Ula');
      await page.waitForSelector(tid('access-results'), { visible: true });
      await page.click(tid('access-add'));
    }
    await press(s, tid('model-save'));
    await dialogClosed(s, 'model-dialog');
    await waitFor(async () => /Admins and 1 more/.test(await rowText('mock-reasoner')), { what: 'shared summary' });
    const row = (await api(base, token, 'GET', '/api/v1/models/base')).find((m) => m.id === 'mock-reasoner');
    if (!row.access_grants.some((g) => g.principal_type === 'user' && g.principal_id === ula.id && g.permission === 'read')) throw new Error(`grants ${JSON.stringify(row.access_grants)}`);
    const seen = await apiModelIds(base, ulaToken);
    if (!seen.includes('mock') || !seen.includes('mock-reasoner') || seen.includes('mock-tools')) throw new Error(`user sees ${seen}`);
  });

  await s.step("change the picker's order", async () => {
    await openModels(s);
    await page.click(tid('order-open'));
    await dialog(s, 'order-dialog');
    const listed = await page.$$eval(`${tid('order-list')} li`, (els) => els.map((e) => e.getAttribute('data-model-id')));
    if (listed[0] !== 'mock' || !listed.includes('mock-reasoner')) throw new Error(`order list ${listed}`);
    const idx = listed.indexOf('mock-reasoner');
    for (let i = 0; i < idx; i++) await page.click(`${tid('order-list')} li[data-model-id="mock-reasoner"] ${tid('order-up')}`);
    await waitFor(async () => (await page.$$eval(`${tid('order-list')} li`, (els) => els[0].getAttribute('data-model-id'))) === 'mock-reasoner', { what: 'moved' });
    await shots(s, SHOTS, 'order-dialog', {
      prepare: async () => {
        if (await page.$(tid('order-dialog'))) return;
        await page.waitForSelector(tid('order-open'), { visible: true });
        await settled(s);
        await page.click(tid('order-open'));
        await dialog(s, 'order-dialog');
      },
    });
    await axe(s, 'order-dialog');
    if (!(await page.$(tid('order-dialog')))) {
      await page.click(tid('order-open'));
      await dialog(s, 'order-dialog');
    }
    // after the reloads the dialog shows the server order again: move once more and save
    for (let i = 0; i < 5; i++) {
      const first = await page.$$eval(`${tid('order-list')} li`, (els) => els[0].getAttribute('data-model-id'));
      if (first === 'mock-reasoner') break;
      await page.click(`${tid('order-list')} li[data-model-id="mock-reasoner"] ${tid('order-up')}`);
    }
    await press(s, tid('order-save'));
    await dialogClosed(s, 'order-dialog');
    await expectToast(s, /Model order saved/);
    const cfg = await api(base, token, 'GET', '/api/v1/configs/models');
    if (cfg.MODEL_ORDER_LIST[0] !== 'mock-reasoner') throw new Error(`order ${cfg.MODEL_ORDER_LIST}`);
    if ((await apiModelIds(base, token))[0] !== 'mock-reasoner') throw new Error('api order');
    await waitFor(async () => (await rowAttrs(s, 'model-row', 'data-model-id'))[0] === 'mock-reasoner', { what: 'rows follow the order' });
    const ids = await pickerIds(s);
    if (ids[0] !== 'mock-reasoner') throw new Error(`picker ${ids}`);
    // back to the connections' order
    await openModels(s);
    await page.click(tid('order-open'));
    await dialog(s, 'order-dialog');
    await press(s, tid('order-reset'));
    await dialogClosed(s, 'order-dialog');
    if ((await api(base, token, 'GET', '/api/v1/configs/models')).MODEL_ORDER_LIST.length) throw new Error('order not cleared');
  });

  await s.step('default models for new chats', async () => {
    const add = `${tid('defaults')} select`;
    await page.select(add, 'mock-reasoner');
    await expectToast(s, /Default models saved/);
    await waitFor(async () => (await api(base, token, 'GET', '/api/config')).default_models === 'mock-reasoner', { what: 'default stored' });
    await waitFor(async () => /Default/.test(await rowText('mock-reasoner')), { what: 'Default tag' });
    await page.select(add, 'mock');
    await waitFor(async () => (await api(base, token, 'GET', '/api/config')).default_models === 'mock-reasoner,mock', { what: 'two defaults' });
    await shots(s, SHOTS, 'models-defaults');
    // a new chat starts with the first default
    await s.goto('/', { waitFor: '[data-testid="model-picker"]' });
    await waitFor(async () => /mock-reasoner/.test(await page.$eval('[data-testid="model-picker"]', (e) => e.innerText)), { what: 'new chat uses the default' });
    await openModels(s);
    await page.click(`${tid('defaults-list')} li[data-model-id="mock-reasoner"] .ui-chip-remove`);
    await waitFor(async () => (await api(base, token, 'GET', '/api/config')).default_models === 'mock', { what: 'one default left' });
  });

  await s.step('search and filter', async () => {
    await page.type('#admin-connections-models-models-search', 'reason');
    await waitFor(async () => (await rowAttrs(s, 'model-row', 'data-model-id')).join() === 'mock-reasoner', { what: 'search' });
    await fill(s, '#admin-connections-models-models-search', 'nothing-like-this');
    await expectText(s, /No model matches/);
    await shots(s, SHOTS, 'models-no-match', {
      prepare: async () => {
        await page.waitForSelector('#admin-connections-models-models-search', { visible: true });
        await settled(s);
        if (!(await page.$eval('#admin-connections-models-models-search', (e) => e.value))) await page.type('#admin-connections-models-models-search', 'nothing-like-this');
        await sleep(200);
      },
    });
    await fill(s, '#admin-connections-models-models-search', '');
    await page.select(FILTER, 'Changed');
    await waitFor(async () => (await rowAttrs(s, 'model-row', 'data-model-id')).sort().join() === 'mock,mock-reasoner,mock-tools', { what: 'changed filter' });
    await page.select(FILTER, 'All');
  });

  await s.step('reset one model, then all', async () => {
    await page.click(`${modelRow('mock-tools')} ${tid('model-reset')}`);
    await page.waitForSelector('[data-testid="confirm-dialog-confirm"]', { visible: true });
    await sleep(300);
    await axe(s, 'model-reset');
    await confirm(s);
    await expectToast(s, /mock-tools reset/);
    await waitFor(async () => !/Tool runner|Hidden/.test(await rowText('mock-tools')), { what: 'row reset' });
    if ((await api(base, token, 'GET', '/api/v1/models/base')).some((m) => m.id === 'mock-tools')) throw new Error('row not deleted');
    let ids = await pickerIds(s);
    if (!ids.includes('mock-tools')) throw new Error(`picker ${ids}`);
    await openModels(s);
    await page.click(tid('reset-all'));
    await expectText(s, /Reset every connection model\?/);
    await confirm(s);
    await expectToast(s, /Connection models reset/);
    await waitFor(async () => (await api(base, token, 'GET', '/api/v1/models/base')).length === 0, { what: 'rows deleted' });
    await waitFor(async () => /Admins only/.test(await rowText('mock')), { what: 'mock reset' });
    if ((await apiModelIds(base, ulaToken)).length) throw new Error('the user still sees models');
    if (!(await page.$eval(tid('reset-all'), (b) => b.disabled))) throw new Error('reset all still enabled');
  });

  await s.step('arena models: add, edit, turn off and on, remove', async () => {
    await page.click(tid('arena-add'));
    await dialog(s, 'arena-dialog');
    await press(s, tid('arena-save'));
    await expectText(s, /Give it a name\./);
    await page.type('#admin-connections-models-arena-name', 'Blind test');
    if ((await page.$eval('#admin-connections-models-arena-id', (e) => e.value)) !== 'blind-test') throw new Error('id not derived from the name');
    await page.type('#admin-connections-models-arena-desc', 'Which reply is better?');
    await page.click(`${tid('arena-models')} input[data-model-id="mock"]`);
    await page.click(`${tid('arena-models')} input[data-model-id="mock-reasoner"]`);
    if (!(await switchOn(s, tid('arena-everyone')))) throw new Error('new arena models should default to everyone');
    await shots(s, SHOTS, 'arena-dialog', {
      prepare: async () => {
        if (await page.$(tid('arena-dialog'))) return;
        await page.waitForSelector(tid('arena-add'), { visible: true });
        await settled(s);
        await page.click(tid('arena-add'));
        await dialog(s, 'arena-dialog');
        await page.type('#admin-connections-models-arena-name', 'Blind test');
        await page.type('#admin-connections-models-arena-desc', 'Which reply is better?');
        await page.click(`${tid('arena-models')} input[data-model-id="mock"]`);
        await page.click(`${tid('arena-models')} input[data-model-id="mock-reasoner"]`);
      },
    });
    await axe(s, 'arena-dialog');
    if (!(await page.$(tid('arena-dialog')))) {
      await page.click(tid('arena-add'));
      await dialog(s, 'arena-dialog');
      await page.type('#admin-connections-models-arena-name', 'Blind test');
      await page.type('#admin-connections-models-arena-desc', 'Which reply is better?');
      await page.click(`${tid('arena-models')} input[data-model-id="mock"]`);
      await page.click(`${tid('arena-models')} input[data-model-id="mock-reasoner"]`);
    }
    await press(s, tid('arena-save'));
    await dialogClosed(s, 'arena-dialog');
    await expectToast(s, /Arena model added/);
    const cfg = await api(base, token, 'GET', '/api/v1/evaluations/config');
    const a = cfg.EVALUATION_ARENA_MODELS[0];
    if (a?.id !== 'blind-test' || a.meta.model_ids.join() !== 'mock,mock-reasoner' || a.meta.access_grants[0].principal_id !== '*') throw new Error(`arena ${JSON.stringify(cfg)}`);
    await waitFor(async () => /Blind test[\s\S]*Everyone[\s\S]*picks from mock, mock-reasoner/.test(await page.$eval(tid('arena'), (e) => e.innerText)), { what: 'arena row' });
    if (!(await apiModelIds(base, ulaToken)).includes('blind-test')) throw new Error('the user does not see the arena model');
    let ids = await pickerIds(s);
    if (!ids.includes('blind-test') || ids.includes('arena-model')) throw new Error(`picker ${ids}`);

    await openModels(s);
    await page.click(tid('arena-edit'));
    await dialog(s, 'arena-dialog');
    if (!(await page.$eval('#admin-connections-models-arena-id', (e) => e.disabled))) throw new Error('id editable after creation');
    await fill(s, '#admin-connections-models-arena-desc', 'Pick the better reply.');
    await press(s, tid('arena-save'));
    await dialogClosed(s, 'arena-dialog');
    await waitFor(async () => (await api(base, token, 'GET', '/api/v1/evaluations/config')).EVALUATION_ARENA_MODELS[0].meta.description === 'Pick the better reply.', { what: 'edited' });

    await flip(s, tid('arena-enabled'));
    await expectToast(s, /Arena turned off/);
    if ((await apiModelIds(base, token)).includes('blind-test')) throw new Error('arena still offered');
    await flip(s, tid('arena-enabled'));
    await waitFor(async () => (await apiModelIds(base, token)).includes('blind-test'), { what: 'arena back' });

    await waitFor(() => page.$eval(tid('arena-remove'), (b) => !b.disabled), { what: 'remove enabled' });
    await press(s, tid('arena-remove'));
    await confirm(s);
    await expectToast(s, /Arena model removed/);
    await expectText(s, /No arena models of your own/);
    ids = await pickerIds(s);
    if (ids.includes('blind-test') || !ids.includes('arena-model')) throw new Error(`picker ${ids}`);
  });
} catch (e) {
  err = e;
} finally {
  if (token) {
    for (const m of await api(base, token, 'GET', '/api/v1/models/base').catch(() => [])) await api(base, token, 'POST', '/api/v1/models/model/delete', { id: m.id }).catch(() => {});
    if (configBefore) await api(base, token, 'POST', '/api/v1/configs/models', configBefore).catch(() => {});
    if (arenaBefore) await api(base, token, 'POST', '/api/v1/evaluations/config', arenaBefore).catch(() => {});
  }
}
await finish(s, err);
