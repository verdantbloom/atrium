// Workspace › Models as the admin, on Atrium API v1 (atrium-server spec/features/models.md, rules 19–28):
// create with every section (icon, prompt, parameters, suggestions, knowledge, tool servers, built-in tools, skills,
// voice blend and speed, capabilities, default features), the model in the chat's picker and answering in a chat,
// editing (a cleared parameter, another voice), a stale save (412), a taken id (409), attachments that no longer
// exist, list search / tags / ownership / order / paging, hide and turn off from the row, clone, export, import with
// warnings, icon problems, delete, keyboard use, screenshots, axe and no sideways scrolling.
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { DESKTOP, axe, finish, launch, noSidewaysScroll, seeder, shots, signIn, sleep, waitFor, waitPath } from '../lib.mjs';
import {
  FAILS,
  PICTURE,
  SHOTS,
  choose,
  confirmDialog,
  downloads,
  expectNoText,
  expectText,
  expectToast,
  fill,
  openEditor,
  openList,
  rowAction,
  rowActions,
  rowIds,
  rowSel,
  save,
  saveAndBack,
  setSwitch,
  shotName,
  switchState,
  valueOf,
} from './helpers.js';

const s = await launch(process.argv[2], { tag: 'workspace-models', out: FAILS });
const { page } = s;
const TMP = fs.mkdtempSync(path.join(os.tmpdir(), 'atrium-wm-'));
const ID = 'research-helper';

let err;
try {
  const seed = await seeder(s.BASE);
  const model = (id) => seed.call('GET', `/api/v1/models/${encodeURIComponent(id)}`);
  const kb = await seed.knowledgeBase({ name: 'Style guide', description: 'House rules' });
  const skill = await seed.call('POST', '/api/v1/skills', { slug: 'cite-sources', name: 'Cite sources', description: 'How we cite', instructions: 'Number every source.' });
  const weather = await seed.call('POST', '/api/v1/tool-servers', { name: 'Weather', kind: 'openapi', config: { baseUrl: 'http://127.0.0.1:9', local: true, auth: { type: 'none' } } });
  const nextDownload = await downloads(page, path.join(TMP, 'downloads'));

  await s.step('the sidebar opens Models; an empty workspace explains what models are', async () => {
    await signIn(s);
    await s.goto('/workspace', { waitFor: '[data-testid="sidebar"]' });
    await page.click('#main a[href="/workspace/models"], [data-testid="sidebar"] a[href="/workspace/models"]');
    await page.waitForSelector('[data-testid="workspace-models-page"]', { visible: true });
    await expectText(s, /No models yet/);
    await expectText(s, /shows up in the chat's model picker/);
    await shots(s, SHOTS, shotName('empty'));
    await axe(s, 'empty list');
  });

  await s.step('MODEL-1 create: validation, then every section filled in', async () => {
    await page.click('[data-testid="workspace-models-new"]');
    await waitPath(s, /^\/workspace\/models\/new$/);
    await page.waitForSelector('#workspace-models-name', { visible: true });
    await waitFor(() => page.evaluate(() => document.activeElement?.id === 'workspace-models-name'), { what: 'focus on the name' });
    await s.idle();
    // nothing filled in: the problems are shown next to the fields, nothing is sent
    await save(s);
    await expectText(s, /Give the model a name/);
    await expectText(s, /Choose the model it builds on/);
    await expectText(s, /Check the highlighted fields/);
    await page.type('#workspace-models-name', 'Research helper');
    if ((await valueOf(s, '#workspace-models-id')) !== ID) throw new Error('the id did not follow the name');
    await choose(s, '#workspace-models-base', 'mock');
    // icon (cropped and stored by the server on save)
    const [chooser] = await Promise.all([page.waitForFileChooser(), page.click('[data-testid="workspace-models-icon"]')]);
    await chooser.accept([PICTURE]);
    await page.waitForSelector('[data-testid="workspace-models-icon-remove"]', { visible: true });
    await page.type('#workspace-models-description', 'Finds and summarises papers.');
    await page.type('#workspace-models-tag-input', 'work');
    await page.keyboard.press('Enter');
    await page.type('#workspace-models-tag-input', 'papers');
    await page.keyboard.press('Enter');
    await page.type('#workspace-models-system', 'You are a careful research assistant. Cite your sources.');
    await page.click('[data-testid="workspace-models-suggestion-add"]');
    await page.type('#workspace-models-suggestion-title-0', 'Summarise a paper');
    await page.type('#workspace-models-suggestion-prompt-0', 'Summarise this paper in five bullet points.');
    await choose(s, '#workspace-models-knowledge-add', kb.id);
    await choose(s, '#workspace-models-tool-servers-add', weather.id);
    await choose(s, '#workspace-models-skills-add', skill.id);
    await expectText(s, /Style guide[\s\S]*Weather[\s\S]*Cite sources/);
    await setSwitch(s, 'workspace-models-builtins-all', false);
    await setSwitch(s, 'workspace-models-builtin-web_search', true);
    await setSwitch(s, 'workspace-models-builtin-notes', true);
    // voice: a mix of two built-in voices and a speed (MODEL-25)
    await choose(s, '#workspace-models-voice-mode', 'Blend');
    await choose(s, '#workspace-models-blend-voice-0', 'af_heart');
    await choose(s, '#workspace-models-blend-voice-1', 'bm_george');
    await fill(s, '#workspace-models-blend-weight-0', '0.7');
    await save(s);
    await expectText(s, /The weights must add up to 1/);
    await fill(s, '#workspace-models-blend-weight-0', '0.6');
    await fill(s, '#workspace-models-blend-weight-1', '0.4');
    await page.type('#workspace-models-voice-speed', '1.1');
    // capabilities and default features (capability_off: a default needs its capability)
    await setSwitch(s, 'workspace-models-cap-usage', true);
    await setSwitch(s, 'workspace-models-default-webSearch', true);
    await setSwitch(s, 'workspace-models-cap-codeInterpreter', false);
    if (!(await page.$eval('[data-testid="workspace-models-default-codeInterpreter"] button[role="switch"]', (b) => b.getAttribute('aria-disabled') === 'true'))) {
      throw new Error('a default feature stays available while its capability is off');
    }
    await page.type('#workspace-models-param-temperature', '0.3');
    await page.type('#workspace-models-param-stop', '###');
    await choose(s, '#workspace-models-param-reasoningEffort', 'low');
    await page.type('#workspace-models-extra', '{"repeat_penalty": 1.1}');
    // desktop only: switching to the phone (touch) viewport reloads the page, which would drop the unsaved form
    await shots(s, SHOTS, shotName('editor-new'), { sizes: [['1440', DESKTOP]] });
    await noSidewaysScroll(s, 'editor (new)');
    await axe(s, 'editor (new)');
    await saveAndBack(s);
    await expectToast(s, /Model created/);
    await page.waitForSelector(rowSel(ID), { visible: true });
    const m = await model(ID);
    const want = {
      kind: 'custom',
      owner: 'Admin',
      myAccess: 'owner',
      version: m.iconUrl ? 2 : 1, // the icon upload increments it
      baseModelId: 'mock',
      tags: 'work,papers',
      systemPrompt: 'You are a careful research assistant. Cite your sources.',
      suggestion: 'Summarise a paper',
      knowledge: kb.id,
      tools: weather.id,
      skills: skill.id,
      builtins: 'web_search,notes',
      voice: 'af_heart:0.6,bm_george:0.4@1.1',
      usage: true,
      webSearchDefault: true,
      codeInterpreter: false,
      temperature: 0.3,
      stop: '###',
      effort: 'low',
      extra: 1.1,
      access: 'none/0',
    };
    const got = {
      kind: m.kind,
      owner: m.owner?.name,
      myAccess: m.myAccess,
      version: m.version,
      baseModelId: m.baseModelId,
      tags: m.tags.join(','),
      systemPrompt: m.systemPrompt,
      suggestion: m.suggestions[0]?.title,
      knowledge: m.knowledgeIds.join(','),
      tools: m.toolServerIds.join(','),
      skills: m.skillIds.join(','),
      builtins: (m.builtinTools || []).join(','),
      voice: `${m.voice?.blend?.map((b) => `${b.voiceId}:${b.weight}`).join(',')}@${m.voice?.speed}`,
      usage: m.capabilities.usage,
      webSearchDefault: m.defaultFeatures.webSearch,
      codeInterpreter: m.capabilities.codeInterpreter,
      temperature: m.params.temperature,
      stop: (m.params.stop || []).join(','),
      effort: m.params.reasoningEffort,
      extra: m.params.extra?.repeat_penalty,
      access: `${m.access.everyone}/${m.access.grants.length}`,
    };
    if (JSON.stringify(got) !== JSON.stringify(want)) throw new Error(`stored ${JSON.stringify(got)}, wanted ${JSON.stringify(want)}`);
    if (!m.iconUrl) throw new Error('the icon was not stored');
    await waitFor(() => page.$eval(`${rowSel(ID)} [data-testid="workspace-models-avatar"] img`, (i) => i.complete && i.naturalWidth === 256).catch(() => false), {
      what: 'the 256 px icon in the row',
    });
  });

  await s.step('MODEL-2 a taken id is refused next to the ID field; reserved ids before sending', async () => {
    await s.goto('/workspace/models/new', { waitFor: '#workspace-models-name' });
    await s.idle();
    await page.type('#workspace-models-name', 'Mock');
    await choose(s, '#workspace-models-base', 'mock');
    await fill(s, '#workspace-models-id', 'my.thing');
    await save(s);
    await expectText(s, /reserved for personal connections/);
    await fill(s, '#workspace-models-id', 'mock');
    s.expectHttp(409, /^\/api\/v1\/models$/, 'POST');
    await save(s);
    await waitFor(() => page.$eval('#workspace-models-id-err', (e) => /taken/i.test(e.textContent)).catch(() => false), { what: 'the id field error' });
    if (new URL(page.url()).pathname !== '/workspace/models/new') throw new Error('left the editor after a failed save');
  });

  await s.step('the model is in the chat model picker and answers in a chat', async () => {
    await openEditor(s, ID);
    await page.waitForSelector('[data-testid="workspace-models-chat"]', { visible: true });
    await page.click('[data-testid="workspace-models-chat"]');
    await waitPath(s, /^\/$/);
    await waitFor(() => page.$eval('[data-testid="model-picker"]', (e) => /Research helper/.test(e.textContent)).catch(() => false), { what: 'the picker shows the model' });
    await page.click('[data-testid="model-picker"]');
    await waitFor(() => page.$eval(`[data-testid="model-option"][data-model="${ID}"]`, (e) => e.getAttribute('aria-selected') === 'true').catch(() => false), {
      what: 'the model checked in the picker menu',
    });
    await page.keyboard.press('Escape');
    await page.waitForSelector('#composer-input:not([disabled])', { visible: true });
    await page.type('#composer-input', 'Hello there');
    await page.keyboard.press('Enter');
    await waitPath(s, /^\/c\/[^/]+$/, 30000);
    await page.waitForSelector('[data-testid="message-assistant"][data-status="completed"]', { visible: true, timeout: 30000 });
    const chatId = new URL(page.url()).pathname.split('/')[2];
    const thread = await seed.call('GET', `/api/v1/chats/${chatId}/thread`);
    const reply = thread.items.find((x) => x.role === 'assistant');
    if (reply?.model !== ID) throw new Error(`the reply came from ${reply?.model}`);
    await s.idle();
  });

  await s.step('edit: a cleared parameter and another voice are stored', async () => {
    await openEditor(s, ID);
    await shots(s, SHOTS, shotName('editor'), { prepare: () => page.waitForSelector('#workspace-models-param-temperature', { visible: true }) });
    if ((await valueOf(s, '#workspace-models-param-temperature')) !== '0.3') throw new Error('the stored temperature is not shown');
    if ((await valueOf(s, '#workspace-models-voice-mode')) !== 'Blend') throw new Error('the stored voice mix is not shown');
    await fill(s, '#workspace-models-param-temperature', '');
    await choose(s, '#workspace-models-voice-mode', 'Single');
    await choose(s, '#workspace-models-voice-id', 'af_heart');
    await fill(s, '#workspace-models-voice-speed', '');
    await saveAndBack(s);
    await expectToast(s, /Model saved/);
    const m = await model(ID);
    if (m.params.temperature !== null) throw new Error(`temperature ${m.params.temperature}`);
    if (m.params.stop?.[0] !== '###') throw new Error('an untouched parameter changed');
    if (m.voice?.voiceId !== 'af_heart' || m.voice?.blend || m.voice?.speed !== null) throw new Error(`voice ${JSON.stringify(m.voice)}`);
  });

  await s.step('a save after someone else changed the model is refused (412) with a clear message', async () => {
    await openEditor(s, ID);
    await fill(s, '#workspace-models-description', 'Changed here.');
    await seed.call('PATCH', `/api/v1/models/${ID}`, { description: 'Changed elsewhere.' });
    s.expectHttp(412, /^\/api\/v1\/models\/research-helper$/, 'PATCH');
    await save(s);
    await expectText(s, /Someone else changed this model/);
    if ((await model(ID)).description !== 'Changed elsewhere.') throw new Error('the stale save overwrote the change');
  });

  await s.step('MODEL-21 an attachment that no longer exists shows "Not available any more" and can be removed', async () => {
    await seed.call('DELETE', `/api/v1/tool-servers/${weather.id}`);
    await openEditor(s, ID);
    await waitFor(
      () => page.$eval(`[data-testid="workspace-models-tool-servers-item"][data-id="${weather.id}"]`, (e) => /Not available any more/.test(e.textContent)).catch(() => false),
      { what: 'the deleted tool server marked' },
    );
    if ((await model(ID)).toolServerIds[0] !== weather.id) throw new Error('the server dropped the deleted id');
    await page.click(`[data-testid="workspace-models-tool-servers-item"][data-id="${weather.id}"] [data-testid="workspace-models-tool-servers-remove"]`);
    await saveAndBack(s);
    if ((await model(ID)).toolServerIds.length !== 0) throw new Error('the id was not removed');
  });

  await s.step('MODEL-17 list: search, tags, ownership, order and paging', async () => {
    for (let i = 1; i <= 26; i++) {
      const n = String(i).padStart(2, '0');
      await seed.call('POST', '/api/v1/models', { kind: 'custom', id: `bulk-${n}`, name: `Bulk ${n}`, baseModelId: 'mock', tags: ['bulk'] });
    }
    await openList(s);
    if ((await rowIds(s)).length !== 24) throw new Error(`first page ${(await rowIds(s)).length} rows`);
    await page.click('[data-testid="workspace-models-more"]');
    await waitFor(async () => (await rowIds(s)).length === 27, { what: 'the second page' });
    if (await page.$('[data-testid="workspace-models-more"]')) throw new Error('"Show more" after the last page');
    if (new Set(await rowIds(s)).size !== 27) throw new Error('a model is listed twice');
    // search (from two characters; by id, tag, owner…)
    await page.type('#workspace-models-search', 'r');
    await expectText(s, /Type at least 2 characters/);
    await page.type('#workspace-models-search', 'esea');
    await waitFor(async () => JSON.stringify(await rowIds(s)) === JSON.stringify([ID]), { what: 'search results' });
    await fill(s, '#workspace-models-search', '');
    await waitFor(async () => (await rowIds(s)).length === 24, { what: 'search cleared' });
    // tag filter
    await waitFor(() => page.$$eval('[data-testid="workspace-models-tag"]', (els) => els.some((e) => e.textContent.includes('papers'))), { what: 'tag chips' });
    await page.$$eval('[data-testid="workspace-models-tag"]', (els) => els.find((e) => e.textContent.includes('papers')).click());
    await waitFor(async () => JSON.stringify(await rowIds(s)) === JSON.stringify([ID]), { what: 'tag filter' });
    await page.$$eval('[data-testid="workspace-models-tag"]', (els) => els.find((e) => e.textContent.includes('papers')).click());
    // order
    await choose(s, '#workspace-models-sort', 'Name');
    await waitFor(async () => (await rowIds(s))[0] === 'bulk-01', { what: 'sorted by name' });
    await shots(s, SHOTS, shotName('list'));
    await axe(s, 'list');
    await noSidewaysScroll(s, 'list');
    // ownership: nothing is shared with the admin
    await choose(s, '#workspace-models-ownership', 'Shared');
    await expectText(s, /No models match/);
    await choose(s, '#workspace-models-ownership', 'All');
    await choose(s, '#workspace-models-sort', 'Updated');
    await waitFor(async () => (await rowIds(s)).length === 24, { what: 'all models again' });
    // the bulk models only served the paging: remove them, so the next steps find the model on the first page
    for (let i = 1; i <= 26; i++) await seed.call('DELETE', `/api/v1/models/bulk-${String(i).padStart(2, '0')}`);
    await openList(s);
    await waitFor(async () => JSON.stringify(await rowIds(s)) === JSON.stringify([ID]), { what: 'the bulk models gone' });
  });

  await s.step('keyboard: the row menu opens and leads to the editor', async () => {
    await page.focus(`${rowSel(ID)} [data-testid="workspace-models-row-menu"]`);
    await page.keyboard.press('Enter');
    await page.waitForSelector('[data-testid="workspace-models-action-edit"]', { visible: true });
    await waitFor(() => page.evaluate(() => document.activeElement?.getAttribute('data-testid') === 'workspace-models-action-edit'), { what: 'focus on the first item' });
    await page.keyboard.press('Enter');
    await waitPath(s, /^\/workspace\/models\/edit\/research-helper$/);
    await page.waitForSelector('#workspace-models-name', { visible: true });
    await s.idle();
    await openList(s);
  });

  await s.step('MODEL-10 hide from the picker and turn off from the row', async () => {
    await rowAction(s, ID, 'hide');
    await expectToast(s, /Hidden from the model picker/);
    await waitFor(() => page.$eval(rowSel(ID), (e) => /Hidden/.test(e.innerText)), { what: 'Hidden tag' });
    const visible = (await seed.call('GET', '/api/v1/models?limit=1000')).items.map((x) => x.id);
    if (visible.includes(ID)) throw new Error('a hidden model is in the default list');
    if (!(await model(ID)).hidden) throw new Error('not hidden');
    await rowAction(s, ID, 'hide');
    await expectToast(s, /Shown in the model picker/);
    await rowAction(s, ID, 'toggle');
    await expectToast(s, /Model turned off/);
    await waitFor(() => page.$eval(rowSel(ID), (e) => /\bOff\b/.test(e.innerText)), { what: 'Off tag' });
    if ((await model(ID)).enabled) throw new Error('still enabled');
    // a turned-off model leaves the chat picker (ModelCatalog reloads)
    if ((await rowActions(s, ID)).includes('chat')) throw new Error('"Chat with it" offered for a turned-off model');
    await rowAction(s, ID, 'toggle');
    await expectToast(s, /Model turned on/);
    await waitFor(async () => (await rowActions(s, ID)).includes('chat'), { what: '"Chat with it" back' });
  });

  await s.step('MODEL-14 clone: a private copy with the same prompt', async () => {
    await rowAction(s, ID, 'clone');
    await expectToast(s, /Copied as “Research helper \(copy\)”/);
    await page.waitForSelector(rowSel(`${ID}-copy`), { visible: true });
    const c = await model(`${ID}-copy`);
    if (c.systemPrompt !== 'You are a careful research assistant. Cite your sources.') throw new Error('prompt not copied');
    if (c.access.everyone !== 'none' || c.access.grants.length || !c.enabled) throw new Error('the copy is not private and on');
  });

  await s.step('export: every model of mine, and one model, as atrium.models.v1', async () => {
    const before = new Set(fs.readdirSync(path.join(TMP, 'downloads')));
    await page.click('[data-testid="workspace-models-export"]');
    const file = await nextDownload(before);
    await expectToast(s, /Exported 2 models/);
    await sleep(300);
    const data = JSON.parse(fs.readFileSync(file, 'utf8'));
    if (data.format !== 'atrium.models.v1' || data.items.length !== 2) throw new Error(`export ${data.format} ${data.items.length}`);
    const item = data.items.find((x) => x.id === ID);
    if (item.voice?.voiceId !== 'af_heart' || item.knowledgeIds[0] !== kb.id || 'access' in item) throw new Error(`exported item ${JSON.stringify(item).slice(0, 300)}`);
    if (!/^data:image\/png;base64,/.test(item.icon || '')) throw new Error('no icon in the export');
    if (!/^atrium-models-\d{4}-\d{2}-\d{2}\.json$/.test(path.basename(file))) throw new Error(`file name ${path.basename(file)}`);
    fs.renameSync(file, path.join(TMP, 'all.json'));
    const before2 = new Set(fs.readdirSync(path.join(TMP, 'downloads')));
    await rowAction(s, ID, 'export');
    const one = JSON.parse(fs.readFileSync(await nextDownload(before2), 'utf8'));
    if (one.items.length !== 1 || one.items[0].id !== ID) throw new Error('the row export holds other models');
  });

  await s.step('MODEL-15 import: taken ids are renamed and unreadable knowledge is dropped, both explained', async () => {
    const data = JSON.parse(fs.readFileSync(path.join(TMP, 'all.json'), 'utf8'));
    const item = data.items.find((x) => x.id === ID);
    item.knowledgeIds = [kb.id, '01a1395e-0000-7000-8000-000000000000'];
    const file = path.join(TMP, 'import.json');
    fs.writeFileSync(file, JSON.stringify({ format: 'atrium.models.v1', items: [item] }));
    const input = await page.$('[data-testid="workspace-models-import-file"]');
    await input.uploadFile(file);
    await expectToast(s, /Imported 1 model\b/);
    await page.waitForSelector('[data-testid="workspace-models-outcome"]', { visible: true });
    const text = await page.$eval('[data-testid="workspace-models-outcome"]', (e) => e.innerText);
    if (!/research-helper-2/.test(text) || !/left out/.test(text)) throw new Error(`warnings shown: ${text}`);
    // desktop only: the phone (touch) viewport reloads the page, which closes the dialog
    await shots(s, SHOTS, shotName('import-warnings'), { sizes: [['1440', DESKTOP]] });
    await axe(s, 'import warnings');
    await page.click('[data-testid="workspace-models-outcome-ok"]');
    await page.waitForSelector(rowSel(`${ID}-2`), { visible: true });
    const imported = await model(`${ID}-2`);
    if (imported.knowledgeIds.join() !== kb.id || imported.voice?.voiceId !== 'af_heart' || !imported.iconUrl) throw new Error('the import lost fields');
    // a file that is not an export is refused before anything is sent
    fs.writeFileSync(path.join(TMP, 'bad.json'), '{"hello": "world"}');
    await (await page.$('[data-testid="workspace-models-import-file"]')).uploadFile(path.join(TMP, 'bad.json'));
    await expectToast(s, /holds no models/);
  });

  await s.step('MODEL-16 icon problems are explained before uploading', async () => {
    await openEditor(s, ID);
    const pdf = path.join(TMP, 'paper.pdf');
    fs.writeFileSync(pdf, '%PDF-1.4\n');
    let [chooser] = await Promise.all([page.waitForFileChooser(), page.click('[data-testid="workspace-models-icon"]')]);
    await chooser.accept([pdf]);
    await waitFor(() => page.$eval('[data-testid="workspace-models-icon-error"]', (e) => /PNG, JPEG, WebP or GIF/.test(e.textContent)).catch(() => false), { what: 'type error' });
    const big = path.join(TMP, 'big.png');
    fs.writeFileSync(big, Buffer.concat([fs.readFileSync(PICTURE), Buffer.alloc(3 * 1024 * 1024)]));
    [chooser] = await Promise.all([page.waitForFileChooser(), page.click('[data-testid="workspace-models-icon"]')]);
    await chooser.accept([big]);
    await waitFor(() => page.$eval('[data-testid="workspace-models-icon-error"]', (e) => /2 MB/.test(e.textContent)).catch(() => false), { what: 'size error' });
    // remove the stored icon
    await page.click('[data-testid="workspace-models-icon-remove"]');
    await saveAndBack(s);
    if ((await model(ID)).iconUrl !== null) throw new Error('the icon was not removed');
  });

  await s.step('MODEL-22 delete from the row and from the editor', async () => {
    await rowAction(s, `${ID}-copy`, 'delete');
    await confirmDialog(s);
    await expectToast(s, /Model deleted/);
    await waitFor(async () => !(await page.$(rowSel(`${ID}-copy`))), { what: 'row gone' });
    await openEditor(s, `${ID}-2`);
    await page.click('[data-testid="workspace-models-delete"]');
    await confirmDialog(s);
    await waitPath(s, /^\/workspace\/models$/);
    for (const id of [`${ID}-copy`, `${ID}-2`]) {
      const gone = await model(id).then(
        () => false,
        (e) => e.status === 404,
      );
      if (!gone) throw new Error(`${id} still exists`);
    }
    // a deleted model's editor says so
    s.expectHttp(404, /^\/api\/v1\/models\/research-helper-2$/, 'GET');
    await s.goto(`/workspace/models/edit/${ID}-2`, { waitFor: '[data-testid="workspace-models-editor"]' });
    await expectText(s, /Model not found/);
    await expectNoText(s, /Save changes/);
  });
} catch (e) {
  err = e;
}
fs.rmSync(TMP, { recursive: true, force: true });
await finish(s, err);
