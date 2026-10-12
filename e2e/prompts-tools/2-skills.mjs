// Skills e2e (admin): empty state, create (id follows the name), form checks and a taken id, search, on/off, edit with
// access (everyone + a group that can edit), delete from the editor.
//
//   node e2e/prompts-tools/2-skills.mjs http://127.0.0.1:21330
import { api, apiToken, axe, clickText, finish, launch, noSidewaysScroll, pathOf, shots, signIn, waitFor, waitPath } from '../lib.mjs';
import {
  SHOTS,
  clearToasts,
  clickNamed,
  clickSwitch,
  confirm,
  count,
  ensureGroup,
  expectText,
  expectToast,
  fill,
  scrollToTop,
  selectByLabel,
  texts,
} from './helpers.js';

const base = process.argv[2];
const s = await launch(base, { tag: 'skills', out: SHOTS });
const { page } = s;

const namesShown = () => texts(s, '[data-testid="skill-row"] .prompts-tools-row-name');
const CONTENT = '# Review\n\n1. Read the diff.\n2. Check the tests.\n3. Point out risky changes first.';

let token;
let groupId;
let existing = 0;
const skill = (id) => api(base, token, 'GET', `/api/v1/skills/id/${id}`).catch(() => null);

try {
  await s.step('seed: a group, no leftovers', async () => {
    token = await apiToken(base);
    groupId = await ensureGroup(api, base, token, 'Writers');
    for (const id of ['code-review', 'release-notes']) {
      if (await skill(id)) await api(base, token, 'DELETE', `/api/v1/skills/id/${id}/delete`);
    }
    existing = (await api(base, token, 'GET', '/api/v1/skills/list')).total;
  });

  await s.step('open Skills from the workspace sidebar', async () => {
    await signIn(s);
    await clickText(s, '[role="tab"]', /^workspace$/i);
    await page.click('[data-testid="nav-skills"]');
    await waitPath(s, /^\/workspace\/skills$/);
    await page.waitForSelector('[data-testid="skills-page"]', { visible: true });
    if (existing === 0) {
      await expectText(s, /No skills yet/);
      await shots(s, SHOTS, 'skills-empty', { prepare: () => page.waitForSelector('[data-testid="skills-page"] .ui-empty', { visible: true }) });
      await axe(s, 'skills-empty');
    } else {
      console.error(`[skills] ${existing} skills already on the server: no empty-state shot`);
    }
  });

  await s.step('create a skill: the id follows the name', async () => {
    await page.click('[data-testid="skills-new"]');
    await waitPath(s, /^\/workspace\/skills\/new$/);
    const refill = async () => {
      await page.waitForSelector('#skill-name', { visible: true });
      if (await page.$eval('#skill-name', (el) => el.value)) return;
      await page.type('#skill-name', 'Code Review');
      await page.type('#skill-description', 'Use when someone asks for a code review.');
      await fill(s, '#skill-content', CONTENT);
      const id = await page.evaluate(() => [...document.querySelectorAll('label')].find((l) => l.textContent === 'Tags').htmlFor);
      await page.type(`[id="${id}"]`, 'dev');
      await page.keyboard.press('Enter');
    };
    await refill();
    const id = await page.$eval('#skill-id', (el) => el.value);
    if (id !== 'code-review') throw new Error(`id ${id}`);
    await shots(s, SHOTS, 'skill-new', { prepare: refill });
    await refill();
    await axe(s, 'skill-new');
    await noSidewaysScroll(s, 'skill-new');
    await page.click('[data-testid="skill-save"]');
    await waitPath(s, /^\/workspace\/skills$/);
    await expectToast(s, /Skill Code Review created/);
    await waitFor(async () => (await namesShown()).includes('Code Review'), { what: 'the new row' });
    const saved = await skill('code-review');
    if (saved?.content !== CONTENT || saved.description !== 'Use when someone asks for a code review.') throw new Error(`stored ${JSON.stringify(saved)}`);
    if (JSON.stringify(saved.meta.tags) !== '["dev"]' || !saved.is_active) throw new Error(`meta ${JSON.stringify(saved.meta)}`);
  });

  await s.step('form checks: empty fields, a bad id, then an id that is taken', async () => {
    await page.click('[data-testid="skills-new"]');
    await page.waitForSelector('#skill-name', { visible: true });
    await page.click('[data-testid="skill-save"]');
    await expectText(s, /Give the skill a name\./);
    await expectText(s, /Give the skill an id\./);
    await expectText(s, /Write the instructions\./);
    await page.type('#skill-name', 'Another');
    await fill(s, '#skill-id', 'a/b');
    await fill(s, '#skill-content', 'x');
    await page.click('[data-testid="skill-save"]');
    await expectText(s, /Use lowercase letters, numbers, dashes and underscores\./);
    s.expectHttp(400, /^\/api\/v1\/skills\/create$/, 'POST');
    await fill(s, '#skill-id', 'code-review');
    await page.click('[data-testid="skill-save"]');
    await expectText(s, /Another skill already uses this id\./);
    if (pathOf(s) !== '/workspace/skills/new') throw new Error('left the form after an error');
    await clickNamed(s, 'Cancel');
    await waitPath(s, /^\/workspace\/skills$/);
  });

  await s.step('search and turn a skill off and on', async () => {
    await api(base, token, 'POST', '/api/v1/skills/create', { id: 'release-notes', name: 'Release notes', description: 'Drafts release notes.', content: '# Notes' });
    await s.goto('/workspace/skills', { waitFor: '[data-testid="skill-row"]' });
    await page.type('#skills-search', 'release');
    await waitFor(async () => JSON.stringify(await namesShown()) === '["Release notes"]', { what: 'search' });
    await fill(s, '#skills-search', '');
    await waitFor(async () => (await namesShown()).length >= 2, { what: 'both skills' });
    await selectByLabel(s, 'Show', 'Shared');
    await expectText(s, /No skills match/);
    await selectByLabel(s, 'Show', 'All');
    await clickSwitch(s, 'Turn Code Review on');
    await waitFor(async () => (await skill('code-review')).is_active === false, { what: 'is_active false' });
    await expectToast(s, /Code Review is off/);
    await clickSwitch(s, 'Turn Code Review on');
    await waitFor(async () => (await skill('code-review')).is_active === true, { what: 'is_active true' });
  });

  await s.step('edit: description, everyone can use it, a group can edit it', async () => {
    await clickNamed(s, 'Edit Code Review');
    await page.waitForSelector('#skill-description', { visible: true });
    if (await page.$('#skill-id')) throw new Error('the id should not be editable');
    await fill(s, '#skill-description', 'Use for pull request reviews.');
    await clickSwitch(s, 'Everyone can use it');
    await selectByLabel(s, 'Add a group', groupId);
    await selectByLabel(s, 'Permission for Writers', 'write');
    await page.click('[data-testid="skill-save"]');
    await waitFor(
      async () => {
        const sk = await skill('code-review');
        const g = sk.access_grants.map((x) => `${x.principal_type}:${x.principal_id}:${x.permission}`).sort();
        return sk.description === 'Use for pull request reviews.' && JSON.stringify(g) === JSON.stringify([`group:${groupId}:read`, `group:${groupId}:write`, 'user:*:read']);
      },
      { what: 'description and grants saved' },
    );
    const sk = await skill('code-review');
    if (sk.content !== CONTENT || JSON.stringify(sk.meta.tags) !== '["dev"]') throw new Error('content or tags lost on update');
    await clearToasts(s);
    await shots(s, SHOTS, 'skill-editor', {
      prepare: async (size) => {
        await page.waitForSelector('.prompts-tools-access-row', { visible: true });
        await clearToasts(s);
        if (size === '1440') await scrollToTop(s, '#skill-content');
      },
    });
    await axe(s, 'skill-editor');
    await noSidewaysScroll(s, 'skill-editor');
  });

  await s.step('delete a skill from its editor', async () => {
    await s.goto('/workspace/skills/release-notes', { waitFor: '[data-testid="skill-delete"]' });
    await page.click('[data-testid="skill-delete"]');
    await confirm(s);
    await waitPath(s, /^\/workspace\/skills$/);
    await expectToast(s, /Skill deleted/);
    await waitFor(async () => !(await namesShown()).includes('Release notes'), { what: 'the row to go' });
    if (await skill('release-notes')) throw new Error('still on the server');
  });

  await s.step('list: screenshots, axe, no sideways scroll', async () => {
    await clearToasts(s);
    await shots(s, SHOTS, 'skills-list', { prepare: () => page.waitForSelector('[data-testid="skill-row"]', { visible: true }) });
    await axe(s, 'skills-list');
    await noSidewaysScroll(s, 'skills-list');
    if ((await count(s, '[data-testid="skill-row"]')) < 1) throw new Error('no rows');
  });

  await finish(s);
} catch (err) {
  await finish(s, err);
}
