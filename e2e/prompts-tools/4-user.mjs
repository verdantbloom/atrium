// Prompts, skills and tools as a regular user. Without workspace permissions: shared items are read-only, no create
// buttons, /new explains why, Tools lists only the servers shared with the user. With workspace.prompts and
// sharing.prompts (no public sharing): create a prompt and share it with a person; "everyone" stays off.
// The default permissions are restored at the end (suites may share one database).
//
//   node e2e/prompts-tools/4-user.mjs http://127.0.0.1:21330
import { spawn } from 'node:child_process';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { api, apiToken, axe, clickText, finish, launch, noSidewaysScroll, shots, signIn, waitFor, waitPath } from '../lib.mjs';
import {
  SHOTS,
  clearToasts,
  clickNamed,
  count,
  ensureUser,
  expectText,
  fill,
  switchState,
  texts,
} from './helpers.js';

const HERE = path.dirname(fileURLToPath(import.meta.url));
const base = process.argv[2];
const TOOLS_PORT = Number(new URL(base).port) + 2;
const tools = spawn(process.execPath, [path.resolve(HERE, '../../../harness/fakes/tools-upstream/server.mjs'), String(TOOLS_PORT)], { stdio: 'ignore' });
const stopTools = () => {
  try {
    tools.kill();
  } catch {}
};
process.on('exit', stopTools);

const ROBIN = { name: 'Robin Park', email: 'robin.pt@atrium.test', password: 'robin-pass-123' };
const s = await launch(base, { tag: 'tools-user', out: SHOTS });
const { page } = s;

let token;
let robinId;
let samId;
let defaults;
let promptId;
const commandsShown = () => texts(s, '[data-testid="prompt-row"] .prompts-tools-command');

async function cleanup() {
  if (defaults) await api(base, token, 'POST', '/api/v1/users/default/permissions', defaults).catch(() => {});
}

try {
  await s.step('seed: a user, a prompt shared to read, a public skill, tool servers for them', async () => {
    token = await apiToken(base);
    robinId = await ensureUser(api, base, token, ROBIN);
    samId = await ensureUser(api, base, token, { name: 'Sam Rivera', email: 'sam@atrium.test', password: 'sam-pass-123' });
    defaults = await api(base, token, 'GET', '/api/v1/users/default/permissions');
    const restricted = structuredClone(defaults);
    restricted.workspace = { ...restricted.workspace, prompts: false, prompts_import: false, skills: false, skills_import: false, tools: false, tools_export: false };
    restricted.sharing = { ...restricted.sharing, prompts: false, public_prompts: false };
    await api(base, token, 'POST', '/api/v1/users/default/permissions', restricted);

    for (const p of await api(base, token, 'GET', '/api/v1/prompts/')) {
      if (['handoff', 'robin-notes'].includes(p.command)) await api(base, token, 'DELETE', `/api/v1/prompts/id/${p.id}/delete`);
    }
    const p = await api(base, token, 'POST', '/api/v1/prompts/create', {
      command: 'handoff',
      name: 'Shift handoff',
      content: 'Summarise what the next shift needs to know about {{topic}}.',
      tags: ['ops'],
      access_grants: [{ principal_type: 'user', principal_id: robinId, permission: 'read' }],
    });
    promptId = p.id;
    if (await api(base, token, 'GET', '/api/v1/skills/id/triage').catch(() => null)) await api(base, token, 'DELETE', '/api/v1/skills/id/triage/delete');
    await api(base, token, 'POST', '/api/v1/skills/create', {
      id: 'triage',
      name: 'Triage',
      description: 'Sort incoming issues.',
      content: '# Triage\nLabel, size, assign.',
      access_grants: [{ principal_type: 'user', principal_id: '*', permission: 'read' }],
    });
    await waitFor(() => fetch(`http://127.0.0.1:${TOOLS_PORT}/health`).then((r) => r.ok, () => false), { what: 'the fake tool server' });
    await api(base, token, 'POST', '/api/v1/configs/tool_servers', {
      TOOL_SERVER_CONNECTIONS: [
        {
          type: 'openapi',
          url: `http://127.0.0.1:${TOOLS_PORT}/a`,
          path: 'openapi.json',
          auth_type: 'none',
          key: '',
          spec_type: 'url',
          config: { enable: true, access_grants: [{ principal_type: 'user', principal_id: robinId, permission: 'read' }] },
          info: { id: 'team-weather', name: 'Team weather', description: 'Forecasts for the team' },
        },
        {
          type: 'openapi',
          url: `http://127.0.0.1:${TOOLS_PORT}/b`,
          path: 'openapi.json',
          auth_type: 'none',
          key: '',
          spec_type: 'url',
          config: { enable: true, access_grants: [] },
          info: { id: 'admins-only', name: 'Admins only server' },
        },
      ],
    });
  });

  await s.step('prompts: a shared prompt is read-only, no create button', async () => {
    await signIn(s, ROBIN);
    await clickText(s, '[role="tab"]', /^workspace$/i);
    await page.click('[data-testid="nav-prompts"]');
    await waitFor(async () => (await commandsShown()).includes('/handoff'), { what: 'the shared prompt' });
    if (await page.$('[data-testid="prompts-new"]')) throw new Error('a user without permission sees New prompt');
    const row = await page.evaluateHandle(() =>
      [...document.querySelectorAll('[data-testid="prompt-row"]')].find((r) => r.querySelector('.prompts-tools-command')?.textContent === '/handoff'),
    );
    const rowInfo = await row.evaluate((r) => ({ text: r.innerText, switches: r.querySelectorAll('[role="switch"]').length, buttons: [...r.querySelectorAll('button')].map((b) => b.getAttribute('aria-label')) }));
    if (rowInfo.switches !== 0 || JSON.stringify(rowInfo.buttons) !== '["View /handoff"]') throw new Error(`row controls ${JSON.stringify(rowInfo)}`);
    if (!/by Admin/.test(rowInfo.text)) throw new Error(`owner not shown: ${rowInfo.text}`);
    await selectShow('Mine');
    await expectText(s, /No prompts match/);
    await selectShow('All');
    await clickNamed(s, 'View /handoff');
    await waitPath(s, new RegExp(`^/workspace/prompts/${promptId}$`));
    await expectText(s, /shared with you to use/);
    await expectText(s, /By Admin · updated/);
    const disabled = await page.$eval('#prompt-content', (el) => el.disabled);
    if (!disabled) throw new Error('content is editable');
    if (await page.$('[data-testid="prompt-save"]')) throw new Error('a reader can save');
    if (await page.$('[data-testid="access-editor"]')) throw new Error('a reader sees the access editor');
    await page.waitForSelector('[data-testid="prompt-version"]', { visible: true });
    if (/Make live/.test(await page.$eval('[data-testid="prompt-history"]', (el) => el.innerText))) throw new Error('a reader can change the live version');
    await clearToasts(s);
    await shots(s, SHOTS, 'user-prompt-readonly', { prepare: () => page.waitForSelector('[data-testid="prompt-version"]', { visible: true }) });
    await axe(s, 'user-prompt-readonly');
  });

  await s.step('creating needs permission: /new explains it', async () => {
    await s.goto('/workspace/prompts/new', { waitFor: '[data-testid="sidebar"]' });
    await expectText(s, /You can't create prompts/);
    await s.goto('/workspace/skills/new', { waitFor: '[data-testid="sidebar"]' });
    await expectText(s, /You can't create skills/);
  });

  await s.step('skills: the public skill is read-only', async () => {
    await s.goto('/workspace/skills', { waitFor: '[data-testid="skill-row"]' });
    if (await page.$('[data-testid="skills-new"]')) throw new Error('a user without permission sees New skill');
    await clickNamed(s, 'View Triage');
    await expectText(s, /shared with you to use/);
    if (await page.$('[data-testid="skill-save"]')) throw new Error('a reader can save a skill');
    const content = await page.$eval('#skill-content', (el) => el.value);
    if (content !== '# Triage\nLabel, size, assign.') throw new Error(`content ${JSON.stringify(content)}`);
  });

  await s.step('tools: only the servers shared with the user, nothing to manage', async () => {
    await s.goto('/workspace/tools', { waitFor: '[data-testid="tools-page"]' });
    await waitFor(async () => (await count(s, '[data-testid="tool-row"]')) > 0, { what: 'available tools' });
    const names = await texts(s, '[data-testid="tool-row"] .prompts-tools-row-name');
    if (JSON.stringify(names) !== '["Team weather"]') throw new Error(`tools ${JSON.stringify(names)}`);
    if (await page.$('[data-testid="tools-add"]')) throw new Error('a user sees Add tool server');
    if (await page.$('[data-testid="tool-server-row"]')) throw new Error('a user sees the admin list');
    await expectText(s, /added by an administrator/);
    await shots(s, SHOTS, 'tools-user', { prepare: () => page.waitForSelector('[data-testid="tool-row"]', { visible: true }) });
    await axe(s, 'tools-user');
    await noSidewaysScroll(s, 'tools-user');
  });

  await s.step('with workspace.prompts and sharing.prompts: create and share with a person, not with everyone', async () => {
    const allowed = structuredClone(defaults);
    allowed.workspace = { ...allowed.workspace, prompts: true };
    allowed.sharing = { ...allowed.sharing, prompts: true, public_prompts: false };
    await api(base, token, 'POST', '/api/v1/users/default/permissions', allowed);
    await s.goto('/workspace/prompts', { waitFor: '[data-testid="prompts-new"]' });
    await page.click('[data-testid="prompts-new"]');
    await page.waitForSelector('#prompt-name', { visible: true });
    await page.type('#prompt-name', 'Robin notes');
    await fill(s, '#prompt-content', 'Take notes on {{topic}}.');
    if ((await switchState(s, 'Everyone can use it')) !== false) throw new Error('everyone switch missing');
    const everyoneDisabled = await page.evaluate(
      () => [...document.querySelectorAll('[role="switch"]')].find((x) => x.textContent.trim() === 'Everyone can use it').getAttribute('aria-disabled') === 'true',
    );
    if (!everyoneDisabled) throw new Error('public sharing should be disabled');
    await expectText(s, /Sharing with everyone needs permission from an administrator\./);
    const personId = await page.evaluate(() => [...document.querySelectorAll('label')].find((l) => l.textContent === 'Add a person').htmlFor);
    await page.type(`[id="${personId}"]`, 'Sam');
    await clickNamed(s, 'Share with Sam Rivera');
    await page.waitForSelector('.prompts-tools-access-row', { visible: true });
    await clearToasts(s);
    await shots(s, SHOTS, 'user-prompt-new', {
      prepare: async () => {
        await page.waitForSelector('#prompt-name', { visible: true });
        if (await page.$eval('#prompt-name', (el) => el.value)) return;
        await page.type('#prompt-name', 'Robin notes');
        await fill(s, '#prompt-content', 'Take notes on {{topic}}.');
        const id = await page.evaluate(() => [...document.querySelectorAll('label')].find((l) => l.textContent === 'Add a person').htmlFor);
        await page.type(`[id="${id}"]`, 'Sam');
        await clickNamed(s, 'Share with Sam Rivera');
        await page.waitForSelector('.prompts-tools-access-row', { visible: true });
      },
    });
    if (!(await page.$eval('#prompt-name', (el) => el.value))) {
      await page.type('#prompt-name', 'Robin notes');
      await fill(s, '#prompt-content', 'Take notes on {{topic}}.');
      const id = await page.evaluate(() => [...document.querySelectorAll('label')].find((l) => l.textContent === 'Add a person').htmlFor);
      await page.type(`[id="${id}"]`, 'Sam');
      await clickNamed(s, 'Share with Sam Rivera');
    }
    await axe(s, 'user-prompt-new');
    await page.click('[data-testid="prompt-save"]');
    await waitPath(s, /^\/workspace\/prompts$/);
    const userToken = await apiToken(base, ROBIN);
    const mine = (await api(base, userToken, 'GET', '/api/v1/prompts/')).find((x) => x.command === 'robin-notes');
    if (!mine) throw new Error('not created');
    const grants = mine.access_grants.map((g) => `${g.principal_type}:${g.principal_id}:${g.permission}`);
    if (JSON.stringify(grants) !== JSON.stringify([`user:${samId}:read`])) throw new Error(`grants ${JSON.stringify(grants)}`);
    // the row of the admin's prompt is still read-only
    await waitFor(async () => (await commandsShown()).includes('/robin-notes'), { what: 'the new row' });
    if (!(await page.$('[aria-label="Delete /robin-notes"]')) || (await page.$('[aria-label="Delete /handoff"]'))) throw new Error('wrong delete buttons');
  });

  await cleanup();
  await finish(s);
} catch (err) {
  await cleanup();
  await finish(s, err);
}

async function selectShow(value) {
  const id = await page.evaluate(() => [...document.querySelectorAll('label')].find((l) => l.textContent === 'Show').htmlFor);
  await page.select(`[id="${id}"]`, value);
}
