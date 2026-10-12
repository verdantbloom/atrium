// Prompts e2e (admin): empty state, create with a command that follows the name, variables and tags, form checks and
// a taken command, search and filters, on/off, versions (save, make an old one live, delete), access (group, person,
// can-edit, everyone), the composer's `/` list using the new prompt, delete, and a missing prompt.
//
//   node e2e/prompts-tools/1-prompts.mjs http://127.0.0.1:21330
import { api, apiToken, axe, clickText, finish, launch, noSidewaysScroll, pathOf, shots, signIn, sleep, waitFor, waitPath } from '../lib.mjs';
import {
  SHOTS,
  clickNamed,
  clickSwitch,
  confirm,
  count,
  ensureGroup,
  ensureUser,
  expectText,
  expectToast,
  clearToasts,
  fill,
  scrollToTop,
  selectByLabel,
  texts,
} from './helpers.js';

const base = process.argv[2];
const s = await launch(base, { tag: 'prompts', out: SHOTS });
const { page } = s;

const rowTextOf = (command) =>
  page.evaluate(
    (c) => [...document.querySelectorAll('[data-testid="prompt-row"]')].find((r) => r.querySelector('.prompts-tools-command')?.textContent === c)?.innerText ?? '',
    command,
  );
const commandsShown = () => texts(s, '[data-testid="prompt-row"] .prompts-tools-command');

let token;
let samId;
let groupId;
let existing = 0;
const byCommand = async (command) => (await api(base, token, 'GET', '/api/v1/prompts/')).find((p) => p.command === command);

try {
  await s.step('seed: a person and a group to share with', async () => {
    token = await apiToken(base);
    samId = await ensureUser(api, base, token, { name: 'Sam Rivera', email: 'sam@atrium.test', password: 'sam-pass-123' });
    groupId = await ensureGroup(api, base, token, 'Writers');
    existing = (await api(base, token, 'GET', '/api/v1/prompts/list')).total;
    for (const c of ['weekly-report', 'standup']) {
      const p = await byCommand(c);
      if (p) await api(base, token, 'DELETE', `/api/v1/prompts/id/${p.id}/delete`);
    }
    existing = (await api(base, token, 'GET', '/api/v1/prompts/list')).total;
  });

  await s.step('open Prompts from the workspace sidebar', async () => {
    await signIn(s);
    await clickText(s, '[role="tab"]', /^workspace$/i);
    await page.click('[data-testid="nav-prompts"]');
    await waitPath(s, /^\/workspace\/prompts$/);
    await page.waitForSelector('[data-testid="prompts-page"]', { visible: true });
    if (existing === 0) {
      await expectText(s, /No prompts yet/);
      await shots(s, SHOTS, 'prompts-empty', { prepare: () => page.waitForSelector('[data-testid="prompts-page"] .ui-empty', { visible: true }) });
      await axe(s, 'prompts-empty');
    } else {
      console.error(`[prompts] ${existing} prompts already on the server: no empty-state shot`);
    }
  });

  await s.step('create a prompt: the command follows the name, variables and tags are shown', async () => {
    await page.click('[data-testid="prompts-new"]');
    await waitPath(s, /^\/workspace\/prompts\/new$/);
    await page.waitForSelector('#prompt-name', { visible: true });
    const focused = await page.evaluate(() => document.activeElement?.id);
    if (focused !== 'prompt-name') throw new Error(`focus is on ${focused}`);
    await page.type('#prompt-name', 'Weekly report');
    const cmd = await page.$eval('#prompt-command', (el) => el.value);
    if (cmd !== 'weekly-report') throw new Error(`command ${cmd}`);
    await fill(s, '#prompt-content', 'Write the weekly report about {{topic}} for {{USER_NAME}}.');
    await page.waitForSelector('[data-testid="prompt-variables"]', { visible: true });
    const vars = await texts(s, '[data-testid="prompt-variables"] li');
    if (vars.length !== 2 || !/\{\{topic\}\}\s*you type it/.test(vars[0]) || !/\{\{USER_NAME\}\}\s*filled in/.test(vars[1])) {
      throw new Error(`variables ${JSON.stringify(vars)}`);
    }
    const tagsId = await page.evaluate(() => [...document.querySelectorAll('label')].find((l) => l.textContent === 'Tags').htmlFor);
    await page.type(`[id="${tagsId}"]`, 'writing, team');
    await page.keyboard.press('Enter');
    await waitFor(async () => (await count(s, '.prompts-tools-tags .ui-chip')) === 2, { what: 'two tag chips' });
    // The phone viewport reloads the page (puppeteer's mobile emulation): fill the form again for each shot.
    const refill = async () => {
      await page.waitForSelector('#prompt-name', { visible: true });
      if (await page.$eval('#prompt-name', (el) => el.value)) return;
      await page.type('#prompt-name', 'Weekly report');
      await fill(s, '#prompt-content', 'Write the weekly report about {{topic}} for {{USER_NAME}}.');
      const id = await page.evaluate(() => [...document.querySelectorAll('label')].find((l) => l.textContent === 'Tags').htmlFor);
      await page.type(`[id="${id}"]`, 'writing, team');
      await page.keyboard.press('Enter');
    };
    await shots(s, SHOTS, 'prompt-new', { prepare: refill });
    await refill();
    await axe(s, 'prompt-new');
    await noSidewaysScroll(s, 'prompt-new');
    await waitFor(async () => (await count(s, '.prompts-tools-tags .ui-chip')) === 2, { what: 'two tag chips' });
    await page.click('[data-testid="prompt-save"]');
    await waitPath(s, /^\/workspace\/prompts$/);
    await expectToast(s, /Prompt \/weekly-report created/);
    await waitFor(async () => (await commandsShown()).includes('/weekly-report'), { what: 'the new row' });
    const saved = await byCommand('weekly-report');
    if (!saved || saved.name !== 'Weekly report' || saved.content !== 'Write the weekly report about {{topic}} for {{USER_NAME}}.') {
      throw new Error(`stored ${JSON.stringify(saved)}`);
    }
    if (JSON.stringify(saved.tags) !== JSON.stringify(['writing', 'team'])) throw new Error(`tags ${JSON.stringify(saved.tags)}`);
    if (saved.access_grants.length !== 0) throw new Error('a new prompt should be private');
  });

  await s.step('form checks: empty fields, then a command that is taken', async () => {
    await page.click('[data-testid="prompts-new"]');
    await page.waitForSelector('#prompt-name', { visible: true });
    await page.click('[data-testid="prompt-save"]');
    await expectText(s, /Give the prompt a name\./);
    await expectText(s, /Give the prompt a command\./);
    await expectText(s, /Write the prompt text\./);
    await page.type('#prompt-name', 'Weekly again');
    await fill(s, '#prompt-command', 'two words');
    await fill(s, '#prompt-content', 'x');
    await page.click('[data-testid="prompt-save"]');
    await expectText(s, /no spaces/);
    s.expectHttp(400, /^\/api\/v1\/prompts\/create$/, 'POST');
    await fill(s, '#prompt-command', '/weekly-report');
    await page.click('[data-testid="prompt-save"]');
    await expectText(s, /Another prompt already uses \/weekly-report\./);
    if (pathOf(s) !== '/workspace/prompts/new') throw new Error('left the form after an error');
    await clickNamed(s, 'Cancel');
    await waitPath(s, /^\/workspace\/prompts$/);
  });

  await s.step('search, filter by tag and by owner, sort', async () => {
    await api(base, token, 'POST', '/api/v1/prompts/create', { command: 'standup', name: 'Standup notes', content: 'Yesterday, today, blockers.', tags: ['team'] });
    await s.goto('/workspace/prompts', { waitFor: '[data-testid="prompt-row"]' });
    await waitFor(async () => (await commandsShown()).includes('/standup'), { what: 'the seeded prompt' });
    await page.type('#prompts-search', 'blockers');
    await waitFor(async () => JSON.stringify(await commandsShown()) === '["/standup"]', { what: 'search by text' });
    await fill(s, '#prompts-search', '');
    await selectByLabel(s, 'Tag', 'writing');
    await waitFor(async () => JSON.stringify(await commandsShown()) === '["/weekly-report"]', { what: 'tag filter' });
    await selectByLabel(s, 'Tag', '');
    await selectByLabel(s, 'Show', 'Shared');
    await expectText(s, /No prompts match/);
    await selectByLabel(s, 'Show', 'Mine');
    await waitFor(async () => (await commandsShown()).length >= 2, { what: 'my prompts' });
    await selectByLabel(s, 'Show', 'All');
    await selectByLabel(s, 'Sort', 'Name');
    await waitFor(
      async () => {
        const c = await commandsShown();
        return c.indexOf('/standup') < c.indexOf('/weekly-report');
      },
      { what: 'name order (Standup notes before Weekly report)' },
    );
  });

  await s.step('turn a prompt off and back on', async () => {
    await clickSwitch(s, 'Use /standup in chats');
    await expectToast(s, /\/standup is off/);
    await waitFor(async () => (await api(base, token, 'GET', '/api/v1/prompts/list?query=standup')).items[0].is_active === false, { what: 'is_active false' });
    await waitFor(async () => /\bOff\b/.test(await rowTextOf('/standup')), { what: 'the row marked off' });
    await clickSwitch(s, 'Use /standup in chats');
    await waitFor(async () => (await api(base, token, 'GET', '/api/v1/prompts/list?query=standup')).items[0].is_active === true, { what: 'is_active true' });
  });

  await s.step('edit: a new version, make the first one live again, delete the newer one', async () => {
    await clickNamed(s, 'Edit /weekly-report');
    await page.waitForSelector('[data-testid="prompt-history"] [data-testid="prompt-version"]', { visible: true });
    if ((await count(s, '[data-testid="prompt-version"]')) !== 1) throw new Error('expected one version');
    await fill(s, '#prompt-content', 'Write a short weekly report about {{topic}}.');
    await page.type('#prompt-note', 'Shorter');
    await page.click('[data-testid="prompt-save"]');
    await expectToast(s, /Saved/);
    await waitFor(async () => (await count(s, '[data-testid="prompt-version"]')) === 2, { what: 'two versions' });
    const first = await texts(s, '[data-testid="prompt-version"] .prompts-tools-version-head');
    if (!/Shorter/.test(first[0]) || !/Live/.test(first[0]) || /Live/.test(first[1])) throw new Error(`versions ${JSON.stringify(first)}`);
    if ((await byCommand('weekly-report')).content !== 'Write a short weekly report about {{topic}}.') throw new Error('content not saved');
    // the older version back
    const older = (await page.$$('[data-testid="prompt-version"]'))[1];
    const makeLive = await older.$$('button');
    await makeLive[0].click();
    await expectToast(s, /That version is live now/);
    await waitFor(async () => (await page.$eval('#prompt-content', (el) => el.value)).startsWith('Write the weekly report about'), { what: 'the form shows v1' });
    if ((await byCommand('weekly-report')).content !== 'Write the weekly report about {{topic}} for {{USER_NAME}}.') throw new Error('v1 not live on the server');
    await clickNamed(s, 'Delete the version "Shorter"');
    await confirm(s);
    await expectToast(s, /Version deleted/);
    await waitFor(async () => (await count(s, '[data-testid="prompt-version"]')) === 1, { what: 'one version left' });
  });

  await s.step('access: a group can use it, a person can edit it, then everyone', async () => {
    await selectByLabel(s, 'Add a group', groupId);
    await page.waitForSelector('.prompts-tools-access-row', { visible: true });
    const personId = await page.evaluate(() => [...document.querySelectorAll('label')].find((l) => l.textContent === 'Add a person').htmlFor);
    await page.type(`[id="${personId}"]`, 'Sam');
    await clickNamed(s, 'Share with Sam Rivera');
    await waitFor(async () => (await count(s, '.prompts-tools-access-row')) === 2, { what: 'two access rows' });
    await selectByLabel(s, 'Permission for Sam Rivera', 'write');
    await page.click('[data-testid="prompt-save"]');
    const want = JSON.stringify([`group:${groupId}:read`, `user:${samId}:read`, `user:${samId}:write`].sort());
    const grantsNow = async () =>
      JSON.stringify((await byCommand('weekly-report')).access_grants.map((g) => `${g.principal_type}:${g.principal_id}:${g.permission}`).sort());
    await waitFor(async () => (await grantsNow()) === want, { what: `grants ${want}` });
    // saving access didn't add a version
    if ((await count(s, '[data-testid="prompt-version"]')) !== 1) throw new Error('access change added a version');
    await clearToasts(s);
    await shots(s, SHOTS, 'prompt-editor', {
      prepare: async (size) => {
        await page.waitForSelector('.prompts-tools-access-row', { visible: true });
        await clearToasts(s);
        // the phone shot shows the top of the form, the desktop one the access and versions below it
        if (size === '1440') await scrollToTop(s, '.prompts-tools-access');
      },
    });
    await axe(s, 'prompt-editor');
    await noSidewaysScroll(s, 'prompt-editor');
    await clickSwitch(s, 'Everyone can use it');
    await page.click('[data-testid="prompt-save"]');
    await waitFor(async () => (await byCommand('weekly-report')).access_grants.some((g) => g.principal_id === '*'), { what: 'a public grant' });
    await page.click('.prompts-tools-back');
    await waitPath(s, /^\/workspace\/prompts$/);
    await waitFor(async () => /Everyone, 1 group, 1 person/.test(await rowTextOf('/weekly-report')), { what: 'access summary on the row' });
  });

  await s.step("the composer's / list inserts the new prompt", async () => {
    await s.goto('/', { waitFor: '#composer-input' });
    await page.click('#composer-input');
    await page.keyboard.type('/week');
    await page.waitForSelector('[data-testid="composer-suggest-row"]', { visible: true });
    const rows = await texts(s, '[data-testid="composer-suggest-row"]');
    if (!rows.some((r) => r.includes('/weekly-report'))) throw new Error(`suggestions ${JSON.stringify(rows)}`);
    await page.keyboard.press('Enter');
    await waitFor(async () => (await page.$eval('#composer-input', (el) => el.value)) === 'Write the weekly report about {{topic}} for Admin.', {
      what: 'the prompt text with the name filled in',
    });
  });

  await s.step('delete a prompt from the list', async () => {
    await s.goto('/workspace/prompts', { waitFor: '[data-testid="prompt-row"]' });
    await clickNamed(s, 'Delete /standup');
    await page.waitForSelector('[data-testid="confirm-dialog-confirm"]', { visible: true });
    await sleep(250);
    await shots(s, SHOTS, 'prompt-delete', {
      prepare: async () => {
        if (!(await page.$('[data-testid="confirm-dialog-confirm"]'))) await clickNamed(s, 'Delete /standup');
        await page.waitForSelector('[data-testid="confirm-dialog-confirm"]', { visible: true });
        await sleep(250);
      },
    });
    if (!(await page.$('[data-testid="confirm-dialog-confirm"]'))) await clickNamed(s, 'Delete /standup');
    await sleep(250);
    await axe(s, 'prompt-delete');
    await confirm(s);
    await expectToast(s, /Prompt deleted/);
    await waitFor(async () => !(await commandsShown()).includes('/standup'), { what: 'the row to go' });
    if (await byCommand('standup')) throw new Error('still on the server');
  });

  await s.step('list: screenshots, axe, no sideways scroll', async () => {
    await s.goto('/workspace/prompts', { waitFor: '[data-testid="prompt-row"]' });
    await clearToasts(s);
    await shots(s, SHOTS, 'prompts-list', { prepare: () => page.waitForSelector('[data-testid="prompt-row"]', { visible: true }) });
    await axe(s, 'prompts-list');
    await noSidewaysScroll(s, 'prompts-list');
  });

  await s.step('a prompt that does not exist shows "not found"', async () => {
    s.expectHttp(404, /^\/api\/v1\/prompts\/id\/no-such-prompt$/, 'GET');
    await s.goto('/workspace/prompts/no-such-prompt', { waitFor: '[data-testid="sidebar"]' });
    await expectText(s, /Prompt not found/);
  });

  await finish(s);
} catch (err) {
  await finish(s, err);
}
