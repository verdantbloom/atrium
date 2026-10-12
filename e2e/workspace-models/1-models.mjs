// Workspace › Models as the seeded admin: create (every section), the model in the chat's picker and in a chat,
// edit, search / tags / filters / order / paging, hide and show, turn off and on, clone, export, import, delete.
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { launch, signIn, shots, axe, noSidewaysScroll, apiToken, api, finish, waitFor, sleep, pathOf, waitPath } from '../lib.mjs';
import {
  SHOTS,
  expectText,
  expectNoText,
  expectToast,
  fill,
  choose,
  valueByLabel,
  switchState,
  flip,
  rowSel,
  rowIds,
  openList,
  rowAction,
  confirm,
  ensureUser,
  UMA,
} from './helpers.js';

const base = process.argv[2];
const s = await launch(base, { tag: 'workspace-models', out: SHOTS });
const { page } = s;
const PICTURE = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '../../design/shot-empty.png');
const DOWNLOADS = fs.mkdtempSync(path.join(os.tmpdir(), 'atrium-wm-dl-'));
/** A model in the chat's model picker (the composer's or the chat thread's top bar). */
const option = (id) => `[data-testid="model-option"][data-model="${id}"], [data-testid="model-option-${id}"]`;
/** Click Save (through the DOM: a toast in the corner may cover the button). */
const save = () => page.$eval('[data-testid="workspace-models-save"]', (b) => b.click());
const count = (sel) => page.$$eval(sel, (els) => els.length);

/** The stored record, through the API (not the page). */
const record = (token, id) => api(base, token, 'GET', `/api/v1/models/model?id=${encodeURIComponent(id)}`);
const pickerIds = async (token) => (await api(base, token, 'GET', '/api/models')).data.map((m) => m.id);

let err;
try {
  const token = await apiToken(base);
  const kb = await api(base, token, 'POST', '/api/v1/knowledge/create', { name: 'Style guide', description: 'House rules' });
  const group = await api(base, token, 'POST', '/api/v1/groups/create', { name: 'Reviewers', description: 'People who review code' });
  const uma = await ensureUser(base, token, UMA);
  const cdp = await page.createCDPSession();
  await cdp.send('Browser.setDownloadBehavior', { behavior: 'allow', downloadPath: DOWNLOADS });

  await s.step('sign in', () => signIn(s));

  await s.step('the sidebar opens Models; an empty workspace explains what models are', async () => {
    await s.goto('/workspace', { waitFor: '[data-testid="sidebar"]' });
    await s.page.click('a[href="/workspace/models"]');
    await page.waitForSelector('[data-testid="workspace-models-page"]', { visible: true });
    await waitFor(async () => !(await page.$('.ui-skeleton')), { what: 'list loaded' });
    await expectText(s, /No models yet/);
    await expectText(s, /shows up in the chat's model picker/);
    await shots(s, SHOTS, 'empty');
    await axe(s, 'empty');
  });

  await s.step('create a model with every section filled in', async () => {
    await page.click('[data-testid="workspace-models-new"]');
    await waitPath(s, /^\/workspace\/models\/new$/);
    await page.waitForSelector('#workspace-models-name', { visible: true });
    // the name has focus; the id follows the name
    await waitFor(() => page.evaluate(() => document.activeElement?.id === 'workspace-models-name'), { what: 'focus on the name' });
    await shots(s, SHOTS, 'editor-new', { prepare: () => page.waitForSelector('#workspace-models-name', { visible: true }) });
    await page.waitForSelector('#workspace-models-name', { visible: true });
    await page.type('#workspace-models-name', 'Code Reviewer');
    if ((await page.$eval('#workspace-models-id', (e) => e.value)) !== 'code-reviewer') throw new Error('id did not follow the name');
    // saving without a base model shows the errors
    await save();
    await expectText(s, /Choose the model it builds on/);
    await expectText(s, /Check the highlighted fields/);
    await choose(s, 'Base model', 'mock');
    await page.type('#workspace-models-description', 'Reviews diffs for bugs and style.');
    await page.type('#workspace-models-tag-input', 'work');
    await page.keyboard.press('Enter');
    await page.type('#workspace-models-tag-input', 'review,');
    await waitFor(async () => (await count('.workspace-models-tag-edit .ui-chip')) === 2, { what: 'two tags' });
    // picture
    const file = await page.$('[data-testid="workspace-models-picture-file"]');
    await file.uploadFile(PICTURE);
    await page.waitForSelector('.workspace-models-picture img[src^="data:image/"]', { visible: true });
    await page.type('#workspace-models-system', 'You review code. Be brief.');
    // suggested prompts
    await page.click('[data-testid="workspace-models-suggestion-add"]');
    await page.type('#workspace-models-suggestion-0', 'Review this diff');
    await page.click('[data-testid="workspace-models-suggestion-add"]');
    await page.type('#workspace-models-suggestion-1', 'Spot the bug');
    // knowledge
    await choose(s, 'Attach a knowledge base', kb.id);
    await waitFor(async () => /Style guide/.test(await page.$eval('[data-testid="workspace-models-knowledge"]', (e) => e.innerText)), { what: 'knowledge attached' });
    // tools: none on a fresh server
    await page.waitForSelector('[data-testid="workspace-models-no-tools"]');
    // capabilities and default features
    if (await switchState(s, 'workspace-models-cap-usage')) throw new Error('usage should start off');
    await flip(s, 'workspace-models-cap-vision');
    await flip(s, 'workspace-models-default-web_search');
    await flip(s, 'workspace-models-cap-code_interpreter');
    if (!(await page.$eval('[data-testid="workspace-models-default-code_interpreter"] button', (b) => b.getAttribute('aria-disabled') === 'true')))
      throw new Error('default code interpreter should need its capability');
    // parameters, with a bad value first
    await page.type('#workspace-models-param-temperature', '0.4');
    await page.type('#workspace-models-param-max_tokens', 'lots');
    await page.type('#workspace-models-param-stop', '###, END');
    await save();
    await expectText(s, /Enter a number/);
    await fill(s, '#workspace-models-param-max_tokens', '512');
    // access: everyone may use it; the Reviewers group and Uma may edit it
    await choose(s, 'Who can use it', 'public');
    await page.type('#workspace-models-access-search', 'Review');
    await page.waitForSelector('[data-testid="workspace-models-access-results"]', { visible: true });
    await page.click('[data-testid="workspace-models-access-add"]');
    await page.type('#workspace-models-access-search', 'uma@');
    await waitFor(async () => /Uma Reviewer/.test((await page.$eval('[data-testid="workspace-models-access-results"]', (e) => e.innerText).catch(() => '')) || ''), {
      what: 'Uma in the results',
    });
    await page.click('[data-testid="workspace-models-access-add"]');
    await waitFor(async () => (await count('[data-testid="workspace-models-access-row"]')) === 2, { what: 'two people on the list' });
    await choose(s, 'Access for Uma Reviewer', 'write');
    await choose(s, 'Access for Reviewers', 'write');
    await axe(s, 'editor-new');
    await s.navigating(async () => {
      await save();
      await waitPath(s, /^\/workspace\/models$/);
    });
    await expectToast(s, /Model created/);
    await page.waitForSelector(rowSel('code-reviewer'), { visible: true });
    await page.waitForSelector(`${rowSel('code-reviewer')} .workspace-models-avatar img`, { visible: true });
  });

  await s.step('the server stored what the form said', async () => {
    const m = await record(token, 'code-reviewer');
    const want = (cond, what) => {
      if (!cond) throw new Error(`${what}: ${JSON.stringify(m)}`);
    };
    want(m.name === 'Code Reviewer' && m.base_model_id === 'mock', 'name/base');
    want(m.meta.description === 'Reviews diffs for bugs and style.', 'description');
    want(/^data:image\/(webp|png);base64,/.test(m.meta.profile_image_url || ''), 'picture');
    want(JSON.stringify(m.meta.tags) === JSON.stringify([{ name: 'work' }, { name: 'review' }]), 'tags');
    want(m.params.system === 'You review code. Be brief.', 'system prompt');
    want(m.params.temperature === 0.4 && m.params.max_tokens === 512, 'numbers');
    want(JSON.stringify(m.params.stop) === JSON.stringify(['###', 'END']), 'stop words');
    want(m.meta.suggestion_prompts.map((p) => p.content).join('|') === 'Review this diff|Spot the bug', 'suggestions');
    want(m.meta.knowledge.length === 1 && m.meta.knowledge[0].id === kb.id && m.meta.knowledge[0].type === 'collection', 'knowledge');
    want(m.meta.capabilities.vision === false && m.meta.capabilities.code_interpreter === false && m.meta.capabilities.web_search === true, 'capabilities');
    want(JSON.stringify(m.meta.defaultFeatureIds) === JSON.stringify(['web_search']), 'default features');
    const grants = m.access_grants.map((g) => `${g.principal_type}:${g.principal_id}:${g.permission}`).sort();
    const expected = [`group:${group.id}:read`, `group:${group.id}:write`, `user:*:read`, `user:${uma.id}:read`, `user:${uma.id}:write`].sort();
    want(JSON.stringify(grants) === JSON.stringify(expected), `grants ${grants}`);
    want(m.is_active === true && m.meta.hidden === false, 'on and visible');
  });

  await s.step("the new model is in the chat's model picker and answers in a chat", async () => {
    if (!(await pickerIds(token)).includes('code-reviewer')) throw new Error('not in /api/models');
    await rowAction(s, 'code-reviewer', 'chat');
    await waitPath(s, /^\/$/);
    await page.waitForSelector('#composer-input', { visible: true });
    await waitFor(async () => /Code Reviewer/.test(await page.$eval('[data-testid="model-picker"]', (b) => b.innerText)), { what: 'the model on the picker button' });
    await page.click('[data-testid="model-picker"]');
    await page.waitForSelector(option('code-reviewer'), { visible: true });
    await page.keyboard.press('Escape');
    await page.type('#composer-input', 'Hello reviewer');
    await s.navigating(async () => {
      await page.keyboard.press('Enter');
      await waitPath(s, /^\/c\//, 20000);
    });
    await waitFor(async () => (await count('[data-testid="composer-stop"]')) === 0 && (await count('[data-testid="composer-send"]')) === 1, {
      timeout: 40000,
      what: 'the reply to finish',
    });
    const chatId = pathOf(s).split('/')[2];
    const chat = await api(base, token, 'GET', `/api/v1/chats/${chatId}`);
    const msgs = Object.values(chat.chat.history.messages);
    const reply = msgs.find((m) => m.role === 'assistant');
    if (!reply || reply.model !== 'code-reviewer' || !reply.content) throw new Error(`reply: ${JSON.stringify(reply)}`);
  });

  await s.step('edit: the form shows the stored values; changes are saved', async () => {
    await openList(s);
    await page.click(`${rowSel('code-reviewer')} [data-testid="workspace-models-row-link"]`);
    await waitPath(s, /^\/workspace\/models\/edit\/code-reviewer$/);
    await page.waitForSelector('#workspace-models-name', { visible: true });
    await waitFor(async () => (await page.$eval('#workspace-models-name', (e) => e.value)) === 'Code Reviewer', { what: 'name loaded' });
    if ((await page.$eval('[data-testid="workspace-models-id-value"]', (e) => e.textContent)) !== 'code-reviewer') throw new Error('id shown');
    if ((await page.$eval('#workspace-models-param-temperature', (e) => e.value)) !== '0.4') throw new Error('temperature shown');
    if ((await valueByLabel(s, 'Who can use it')) !== 'public') throw new Error('public shown');
    await waitFor(async () => (await count('[data-testid="workspace-models-access-row"]')) === 2, { what: 'access list loaded' });
    await expectText(s, /uma@atrium\.test/);
    await page.waitForSelector('.workspace-models-picture img', { visible: true });
    const loaded = async () => {
      await page.waitForSelector('.workspace-models-picture img', { visible: true });
      await waitFor(async () => (await count('[data-testid="workspace-models-access-row"]')) === 2, { what: 'access list loaded' });
      await waitFor(async () => !(await page.$('.ui-skeleton')), { what: 'sections loaded' });
    };
    await shots(s, SHOTS, 'editor-edit', { prepare: loaded });
    await loaded();
    await shots(s, SHOTS, 'editor-edit-access', {
      prepare: async () => {
        await loaded();
        await page.$eval('[data-testid="workspace-models-access-list"]', (e) => e.scrollIntoView({ block: 'center' }));
      },
    });
    await loaded();
    await axe(s, 'editor-edit');
    await noSidewaysScroll(s, 'editor-edit');
    await loaded();
    await fill(s, '#workspace-models-description', 'Finds bugs before your users do.');
    await fill(s, '#workspace-models-param-temperature', '');
    await s.navigating(async () => {
      await save();
      await waitPath(s, /^\/workspace\/models$/);
    });
    await expectToast(s, /Model saved/);
    await waitFor(async () => /Finds bugs before your users do/.test(await page.$eval(rowSel('code-reviewer'), (e) => e.innerText)), { what: 'new description in the row' });
    const m = await record(token, 'code-reviewer');
    if ('temperature' in m.params || m.params.max_tokens !== 512) throw new Error(`params after edit ${JSON.stringify(m.params)}`);
    if (m.access_grants.length !== 5 || !/^data:image/.test(m.meta.profile_image_url)) throw new Error('grants or picture lost');
  });

  await s.step('search, tags, filters, order and paging', async () => {
    const seeds = [
      { id: 'sql-helper', name: 'SQL Helper', base_model_id: 'mock-reasoner', meta: { description: 'Writes queries', tags: ['data'] }, params: {} },
      { id: 'translator', name: 'Translator', base_model_id: 'mock', meta: { description: 'French and German', tags: ['language', 'work'] }, params: {} },
      { id: 'umas-notes', name: 'Uma notes', base_model_id: 'mock', meta: { description: 'Shared by Uma' }, params: {} },
    ];
    for (const m of seeds.slice(0, 2)) await api(base, token, 'POST', '/api/v1/models/create', m);
    // a model of Uma's, shared with everyone (admins see it as "shared with me")
    await api(base, token, 'POST', '/api/v1/users/default/permissions', await permsWith(token, { workspace: { models: true } }));
    const umaToken = await apiToken(base, UMA);
    await api(base, umaToken, 'POST', '/api/v1/models/create', seeds[2]);
    await api(base, token, 'POST', '/api/v1/users/default/permissions', await permsWith(token, { workspace: { models: false } }));
    await openList(s);
    await waitFor(async () => (await rowIds(s)).length === 4, { what: 'four rows' });
    await expectText(s, /4 models/);
    // search by base model
    await page.type('#workspace-models-search', 'reasoner');
    await waitFor(async () => JSON.stringify(await rowIds(s)) === '["sql-helper"]', { what: 'search by base model' });
    await fill(s, '#workspace-models-search', 'zzz-nothing');
    await expectText(s, /No models match/);
    await shots(s, SHOTS, 'no-match', { prepare: async () => {
      await waitFor(async () => !(await page.$('.ui-skeleton')), { what: 'list loaded' });
      if (!(await page.$eval('#workspace-models-search', (e) => e.value))) await page.type('#workspace-models-search', 'zzz-nothing');
      await expectText(s, /No models match/);
    } });
    await fill(s, '#workspace-models-search', '');
    await waitFor(async () => (await rowIds(s)).length === 4, { what: 'search cleared' });
    // tag chips (case of the stored tag)
    await waitFor(async () => (await count('[data-testid="workspace-models-tag"]')) >= 4, { what: 'tag chips' });
    await page.$$eval('[data-testid="workspace-models-tag"]', (els) => els.find((e) => e.innerText.trim() === 'work').click());
    await waitFor(async () => JSON.stringify((await rowIds(s)).sort()) === '["code-reviewer","translator"]', { what: 'tag filter' });
    await page.$$eval('[data-testid="workspace-models-tag"]', (els) => els.find((e) => e.innerText.trim() === 'work').click());
    await waitFor(async () => (await rowIds(s)).length === 4, { what: 'tag filter off' });
    // view filters
    await choose(s, 'Show', 'Shared');
    await waitFor(async () => JSON.stringify(await rowIds(s)) === '["umas-notes"]', { what: 'shared with me' });
    await expectText(s, /by Uma Reviewer/);
    await choose(s, 'Show', 'Mine');
    await waitFor(async () => (await rowIds(s)).length === 3 && !(await rowIds(s)).includes('umas-notes'), { what: 'created by me' });
    await choose(s, 'Show', 'All');
    // order by name
    await choose(s, 'Sort by', 'Name');
    await waitFor(async () => JSON.stringify(await rowIds(s)) === '["code-reviewer","sql-helper","translator","umas-notes"]', { what: 'name order' });
    await shots(s, SHOTS, 'list');
    await axe(s, 'list');
    await noSidewaysScroll(s, 'list');
    // paging: 30 rows a page
    for (let i = 1; i <= 28; i++) {
      await api(base, token, 'POST', '/api/v1/models/create', { id: `bulk-${String(i).padStart(2, '0')}`, name: `Bulk ${i}`, base_model_id: 'mock', meta: {}, params: {} });
    }
    await openList(s);
    await expectText(s, /32 models/);
    if ((await rowIds(s)).length !== 30) throw new Error(`first page has ${(await rowIds(s)).length} rows`);
    await page.click('[data-testid="workspace-models-more"]');
    await waitFor(async () => (await rowIds(s)).length === 32, { what: 'second page' });
    if (await page.$('[data-testid="workspace-models-more"]')) throw new Error('"Show more" after the last page');
    for (let i = 1; i <= 28; i++) await api(base, token, 'POST', '/api/v1/models/model/delete', { id: `bulk-${String(i).padStart(2, '0')}` });
  });

  await s.step('hide from the picker and show again', async () => {
    await openList(s);
    await rowAction(s, 'translator', 'hide');
    await expectToast(s, /Hidden from the model picker/);
    await waitFor(async () => /Hidden/.test(await page.$eval(rowSel('translator'), (e) => e.innerText)), { what: 'Hidden tag' });
    const hidden = (await api(base, token, 'GET', '/api/models')).data.find((m) => m.id === 'translator');
    if (hidden?.info?.meta?.hidden !== true) throw new Error('not hidden on the server');
    // the composer's picker no longer lists it
    await s.goto('/', { waitFor: '#composer-input' });
    await page.click('[data-testid="model-picker"]');
    await page.waitForSelector(option('code-reviewer'), { visible: true });
    if (await page.$(option('translator'))) throw new Error('hidden model still in the picker');
    await page.keyboard.press('Escape');
    await openList(s);
    await rowAction(s, 'translator', 'hide');
    await expectToast(s, /Shown in the model picker/);
    await waitFor(async () => !/Hidden/.test(await page.$eval(rowSel('translator'), (e) => e.innerText)), { what: 'Hidden tag gone' });
    const m = await record(token, 'translator');
    if (m.meta.hidden !== false || m.meta.description !== 'French and German' || m.meta.tags.length !== 2) throw new Error(`meta after show ${JSON.stringify(m.meta)}`);
  });

  await s.step('turn off and on again', async () => {
    await rowAction(s, 'translator', 'toggle');
    await expectToast(s, /Model turned off/);
    await waitFor(async () => /\bOff\b/.test(await page.$eval(rowSel('translator'), (e) => e.innerText)), { what: 'Off tag' });
    if ((await pickerIds(token)).includes('translator')) throw new Error('a model that is off is still offered');
    await rowAction(s, 'translator', 'toggle');
    await expectToast(s, /Model turned on/);
    await waitFor(async () => !/\bOff\b/.test(await page.$eval(rowSel('translator'), (e) => e.innerText)), { what: 'Off tag gone' });
    if (!(await pickerIds(token)).includes('translator')) throw new Error('back on but not offered');
  });

  await s.step('clone a model', async () => {
    await rowAction(s, 'code-reviewer', 'clone');
    await waitPath(s, /^\/workspace\/models\/new$/);
    await waitFor(async () => (await page.$eval('#workspace-models-name', (e) => e.value).catch(() => '')) === 'Code Reviewer (copy)', { what: 'clone loaded' });
    if ((await page.$eval('#workspace-models-id', (e) => e.value)) !== 'code-reviewer-copy') throw new Error('clone id');
    if ((await valueByLabel(s, 'Who can use it')) !== 'private') throw new Error('a clone starts private');
    await s.navigating(async () => {
      await save();
      await waitPath(s, /^\/workspace\/models$/);
    });
    await page.waitForSelector(rowSel('code-reviewer-copy'), { visible: true });
    const m = await record(token, 'code-reviewer-copy');
    if (m.params.system !== 'You review code. Be brief.' || m.access_grants.length !== 0 || m.meta.knowledge.length !== 1) throw new Error(`clone ${JSON.stringify(m)}`);
  });

  await s.step('a taken id is reported by the server', async () => {
    await s.goto('/workspace/models/new', { waitFor: '#workspace-models-name' });
    await page.type('#workspace-models-name', 'Translator');
    await choose(s, 'Base model', 'mock');
    s.expectHttp(401, /\/api\/v1\/models\/create$/);
    await save();
    await expectText(s, /already registered/);
    if (pathOf(s) !== '/workspace/models/new') throw new Error('left the editor on an error');
  });

  let exported;
  await s.step('export every model to a JSON file', async () => {
    await openList(s);
    await page.click('[data-testid="workspace-models-export"]');
    await expectToast(s, /Exported \d+ models/);
    const file = await waitFor(() => fs.readdirSync(DOWNLOADS).find((f) => /^atrium-models-\d{4}-\d\d-\d\d\.json$/.test(f)), { what: 'the download' });
    exported = JSON.parse(fs.readFileSync(path.join(DOWNLOADS, file), 'utf8'));
    const ids = exported.map((m) => m.id).sort();
    for (const id of ['code-reviewer', 'code-reviewer-copy', 'sql-helper', 'translator', 'umas-notes']) if (!ids.includes(id)) throw new Error(`${id} missing from ${ids}`);
  });

  await s.step('import models from a file', async () => {
    const pick = exported.filter((m) => m.id === 'sql-helper' || m.id === 'translator').map((m) => ({ ...m, id: `${m.id}-imported`, name: `${m.name} imported` }));
    const file = path.join(DOWNLOADS, 'import.json');
    fs.writeFileSync(file, JSON.stringify(pick));
    const input = await page.$('[data-testid="workspace-models-import-file"]');
    await input.uploadFile(file);
    await expectToast(s, /Imported 2 models/);
    await page.waitForSelector(rowSel('sql-helper-imported'), { visible: true });
    await page.waitForSelector(rowSel('translator-imported'), { visible: true });
    const m = await record(token, 'translator-imported');
    if (m.meta.description !== 'French and German' || m.base_model_id !== 'mock') throw new Error(`imported ${JSON.stringify(m)}`);
    // a broken file is explained, nothing is sent
    fs.writeFileSync(file, '{"not": "models"');
    await input.uploadFile(file);
    await expectToast(s, /isn't valid JSON/);
  });

  await s.step('delete from the list and from the editor', async () => {
    await rowAction(s, 'sql-helper-imported', 'delete');
    await page.waitForSelector('[data-testid="confirm-dialog-confirm"]', { visible: true });
    await sleep(250);
    // the phone screenshot reloads the page (and so does going back to the desktop size): reopen the dialog
    const reopen = async () => {
      if (await page.$('[data-testid="confirm-dialog-confirm"]')) return;
      await page.waitForSelector(rowSel('sql-helper-imported'), { visible: true });
      await rowAction(s, 'sql-helper-imported', 'delete');
      await page.waitForSelector('[data-testid="confirm-dialog-confirm"]', { visible: true });
      await sleep(250);
    };
    await shots(s, SHOTS, 'delete-confirm', { prepare: reopen });
    await reopen();
    await axe(s, 'delete-confirm');
    await confirm(s);
    await expectToast(s, /Model deleted/);
    await waitFor(async () => !(await page.$(rowSel('sql-helper-imported'))), { what: 'row gone' });
    await page.click(`${rowSel('translator-imported')} [data-testid="workspace-models-row-link"]`);
    await page.waitForSelector('[data-testid="workspace-models-delete"]', { visible: true });
    await page.click('[data-testid="workspace-models-delete"]');
    await s.navigating(async () => {
      await confirm(s);
      await waitPath(s, /^\/workspace\/models$/);
    });
    await waitFor(async () => (await rowIds(s)).length > 0 && !(await rowIds(s)).includes('translator-imported'), { what: 'deleted model gone' });
    const left = (await api(base, token, 'GET', '/api/v1/models/list')).items.map((m) => m.id);
    if (left.includes('sql-helper-imported') || left.includes('translator-imported')) throw new Error(`still stored: ${left}`);
  });

  await s.step('a model that does not exist shows a message, not a broken page', async () => {
    s.expectHttp(404, /\/api\/v1\/models\/model$/);
    await s.goto('/workspace/models/edit/no-such-model', { waitFor: '[data-testid="workspace-models-editor"]' });
    await expectText(s, /This model doesn't exist/);
  });

  await s.step('the command palette starts a new model', async () => {
    await s.goto('/workspace/models', { waitFor: '[data-testid="workspace-models-page"]' });
    await page.keyboard.down('Control');
    await page.keyboard.press('/');
    await page.keyboard.up('Control');
    await page.waitForSelector('[role="dialog"] input', { visible: true });
    await page.keyboard.type('New model');
    await waitFor(() => page.evaluate(() => document.querySelector('[role="option"][aria-selected="true"]')?.innerText.trim() === 'New model'), { what: 'palette match' });
    await page.keyboard.press('Enter');
    await waitPath(s, /^\/workspace\/models\/new$/);
    await expectNoText(s, /You can't create models/);
  });

  await s.step('clean up (the suites share one database)', async () => {
    for (const id of ['code-reviewer', 'code-reviewer-copy', 'sql-helper', 'translator', 'umas-notes']) {
      await api(base, token, 'POST', '/api/v1/models/model/delete', { id });
    }
    await api(base, token, 'DELETE', `/api/v1/knowledge/${kb.id}/delete`);
    await api(base, token, 'DELETE', `/api/v1/groups/id/${group.id}/delete`);
  });
} catch (e) {
  err = e;
}
fs.rmSync(DOWNLOADS, { recursive: true, force: true });
await finish(s, err);

/** The default user permissions with `patch` merged in (POST /api/v1/users/default/permissions takes the whole tree). */
async function permsWith(token, patch) {
  const cur = await api(base, token, 'GET', '/api/v1/users/default/permissions');
  for (const [k, v] of Object.entries(patch)) cur[k] = { ...(cur[k] || {}), ...v };
  return cur;
}
