// Prompts e2e (2/5): sharing and people without the admin role (features/prompts.md, permissions.md §4). The admin
// shares a prompt in the access editor (a group can use it, one person can edit it); a group member reads it only
// and loses it when leaving the group; the writer edits but can't change access or delete; a user without
// `workspace.prompts` can't create; sharing keys limit what a creator may offer; import needs both keys.
//
//   node e2e/prompts-tools/2-prompts-people.mjs http://127.0.0.1:22442
import { axe, finish, launch, noSidewaysScroll, seeder, shots, signIn, signOut, sleep, waitFor, waitPath } from '../lib.mjs';
import { SHOTS, choose, clearToasts, clickNamed, count, expectText, expectToast, fill, hasNamed } from './helpers.js';

const s = await launch(process.argv[2], { tag: 'prompts-tools/people', out: new URL('../../build/e2e-fail/prompts-tools', import.meta.url).pathname });
const { page } = s;
const ROW = '[data-testid="prompt-row"]';
const rows = () => page.$$eval(ROW, (els) => els.map((e) => e.dataset.command));

/** `fn` must fail with HTTP `status` (and `code`, when given). */
async function refused(fn, status, code) {
  try {
    await fn();
  } catch (e) {
    if (e.status !== status || (code && e.code !== code)) throw new Error(`expected ${status} ${code ?? ''}, got ${e.status} ${e.code}`);
    return e;
  }
  throw new Error(`expected ${status}, got success`);
}

try {
  const seed = await seeder(s.BASE);
  const ann = await seed.user({ name: 'Ann Plain' });
  const bob = await seed.user({ name: 'Bob Writer' });
  const cara = await seed.user({ name: 'Cara Reader' });
  const dan = await seed.user({ name: 'Dan Importer' });
  const support = await seed.group({ name: 'Support', memberIds: [cara.id] });
  const writers = await seed.group({ name: 'Writers', memberIds: [bob.id], permissions: { 'workspace.prompts': true } });
  await seed.group({ name: 'Importers', memberIds: [dan.id], permissions: { 'workspace.prompts_import': true } });
  const handbook = await seed.call('POST', '/api/v1/prompts', { command: 'handbook', name: 'Support handbook', content: 'Answer politely, {{USER_NAME}}.' });
  await seed.call('POST', '/api/v1/prompts', { command: 'secret', name: 'Private', content: 'Only mine' });

  await s.step('the owner shares in the access editor: a group can use it, a person can edit it', async () => {
    await signIn(s);
    await s.goto(`/workspace/prompts/${handbook.id}`, { waitFor: '[data-testid="access-editor"]' });
    await waitFor(() => page.$$eval('#access-add-group option', (o) => o.some((x) => x.textContent === 'Support')), { what: 'groups listed' });
    const groupValue = await page.$$eval('#access-add-group option', (o) => o.find((x) => x.textContent === 'Support').value);
    await choose(s, '#access-add-group', groupValue);
    await page.type('#access-add-person', 'Bob');
    await clickNamed(s, 'Share with Bob Writer');
    await waitFor(async () => (await count(s, '[data-testid="access-row"]')) === 2, { what: 'two grants' });
    await choose(s, `#access-level-user-${bob.id}`, 'write');
    await page.click('[data-testid="prompt-save"]');
    await expectToast(s, /Saved/);
    const p = await seed.call('GET', `/api/v1/prompts/${handbook.id}`);
    const grants = Object.fromEntries(p.access.grants.map((g) => [`${g.principalType}:${g.principalId}`, g.level]));
    if (grants[`group:${support.id}`] !== 'read' || grants[`user:${bob.id}`] !== 'write' || p.access.everyone !== 'none') {
      throw new Error(`grants ${JSON.stringify(p.access)}`);
    }
    if ((await seed.call('GET', `/api/v1/prompts/${handbook.id}/versions`)).items.length !== 1) throw new Error('access made a version');
    await clearToasts(s);
    await s.idle();
    await shots(s, SHOTS, 'prompts-tools-prompt-access', {
      prepare: async () => page.$eval('[data-testid="access-editor"]', (e) => e.scrollIntoView({ block: 'center' })),
    });
    await signOut(s);
  });

  await s.step('PROMPT-10 a group member reads the shared prompt only', async () => {
    await signIn(s, cara);
    await s.goto('/workspace/prompts', { waitFor: ROW });
    if ((await rows()).join() !== 'handbook') throw new Error(`cara sees ${await rows()}`);
    if (await hasNamed(s, 'Use /handbook in chats')) throw new Error('a reader can turn it off');
    if (await hasNamed(s, 'Delete /handbook')) throw new Error('a reader can delete');
    if (await hasNamed(s, 'New prompt')) throw new Error('cara may not create prompts');
    await clickNamed(s, 'View /handbook');
    await waitPath(s, new RegExp(`/workspace/prompts/${handbook.id}$`));
    await expectText(s, /shared with you to use/);
    if (!(await page.$eval('#prompt-content', (e) => e.disabled))) throw new Error('the text is editable');
    if (await count(s, '[data-testid="prompt-save"]')) throw new Error('a Save button for a reader');
    await page.waitForSelector('[data-testid="prompt-version"]');
    if (await count(s, '[data-testid="prompt-version-restore"]')) throw new Error('a reader can restore');
    await s.idle();
    await shots(s, SHOTS, 'prompts-tools-prompt-readonly');
    await axe(s, 'prompt read-only');
    await noSidewaysScroll(s, 'prompt read-only');
    await refused(() => seed.call('PATCH', `/api/v1/prompts/${handbook.id}`, { content: 'x' }, cara), 403);
  });

  await s.step('PROMPT-10 after leaving the group the prompt is gone (404)', async () => {
    await seed.call('DELETE', `/api/v1/groups/${support.id}/members/${cara.id}`);
    s.expectHttp(404, new RegExp(`^/api/v1/prompts/${handbook.id}$`), 'GET');
    await s.goto(`/workspace/prompts/${handbook.id}`, { waitFor: '[data-testid="sidebar"]' });
    await expectText(s, /Prompt not found/);
    await s.goto('/workspace/prompts', { waitFor: '[data-testid="prompts-page"]' });
    await expectText(s, /No prompts yet/);
    await signOut(s);
  });

  await s.step('a writer edits the text but can neither change access nor delete', async () => {
    await signIn(s, bob);
    await s.goto('/workspace/prompts', { waitFor: ROW });
    await choose(s, '#prompts-ownership', 'Shared');
    await waitFor(async () => (await rows()).join() === 'handbook', { what: 'shared with me' });
    if (await hasNamed(s, 'Delete /handbook')) throw new Error('a writer can delete');
    await clickNamed(s, 'Edit /handbook');
    await page.waitForSelector('#prompt-content', { visible: true });
    await page.waitForSelector('[data-testid="prompt-access-summary"]', { visible: true });
    await expectText(s, /Only the owner can change who has access/);
    if (await count(s, '[data-testid="access-editor"]')) throw new Error('a writer gets the access editor');
    if (await count(s, '[data-testid="prompt-delete"]')) throw new Error('a writer gets Delete');
    await fill(s, '#prompt-content', 'Answer kindly, {{USER_NAME}}.');
    await page.click('[data-testid="prompt-save"]');
    await expectToast(s, /Saved/);
    const versions = await seed.call('GET', `/api/v1/prompts/${handbook.id}/versions`);
    if (versions.items[0].author.id !== bob.id || !versions.items[0].live) throw new Error('the writer\'s version is not live');
    await refused(() => seed.call('PATCH', `/api/v1/prompts/${handbook.id}`, { access: { everyone: 'read', grants: [] } }, bob), 403);
  });

  await s.step('PROMPT-11 a creator without the public key is offered no "everyone"; the server refuses it too', async () => {
    await s.goto('/workspace/prompts/new', { waitFor: '#prompt-name' });
    await page.waitForSelector('[data-testid="access-editor"]');
    const options = await page.$$eval('#access-everyone option', (o) => o.map((x) => x.value));
    if (options.join() !== 'none') throw new Error(`everyone options ${options}`);
    await expectText(s, /Sharing with everyone needs permission/);
    // Groups offered are the creator's own (sharing with a group needs membership).
    await waitFor(() => page.$$eval('#access-add-group option', (o) => o.map((x) => x.textContent).join() === 'Choose a group,Writers'), { what: 'own groups only' });
    await page.type('#prompt-name', 'Release notes');
    await page.type('#prompt-content', 'Summarise the changes.');
    await choose(s, '#access-add-group', writers.id);
    await page.click('[data-testid="prompt-save"]');
    await expectToast(s, /Prompt \/release-notes created/);
    const mine = (await seed.call('GET', '/api/v1/prompts?ownership=mine', undefined, bob)).items;
    if (mine.length !== 1 || mine[0].access.grants[0]?.principalId !== writers.id) throw new Error(`bob's prompt ${JSON.stringify(mine)}`);
    const e = await refused(() => seed.call('POST', '/api/v1/prompts', { command: 'pub', name: 'P', content: 'x', access: { everyone: 'read', grants: [] } }, bob), 422);
    if (!e.problem.errors.some((f) => f.field === 'access.everyone' && f.code === 'not_allowed')) throw new Error(JSON.stringify(e.problem));
    await signOut(s);
  });

  await s.step('PROMPT-2 without workspace.prompts: no "New prompt", the new-prompt page says so, the server says 403', async () => {
    await signIn(s, ann);
    await s.goto('/workspace/prompts', { waitFor: '[data-testid="prompts-page"]' });
    await expectText(s, /Creating prompts needs an administrator's permission/);
    if (await count(s, '[data-testid="prompts-new"]')) throw new Error('New prompt shown');
    if (await count(s, '[data-testid="prompts-import"]')) throw new Error('Import shown');
    await s.goto('/workspace/prompts/new', { waitFor: '[data-testid="sidebar"]' });
    await expectText(s, /You can't create prompts/);
    const e = await refused(() => seed.call('POST', '/api/v1/prompts', { command: 'x', name: 'x', content: 'x' }, ann), 403, 'permission_denied');
    if (e.problem.permission !== 'workspace.prompts') throw new Error(JSON.stringify(e.problem));
    await signOut(s);
  });

  await s.step('PROMPT-17 import needs workspace.prompts as well as workspace.prompts_import', async () => {
    await signIn(s, dan);
    await s.goto('/workspace/prompts', { waitFor: '[data-testid="prompts-page"]' });
    await sleep(300);
    if (await count(s, '[data-testid="prompts-import"]')) throw new Error('Import offered without workspace.prompts');
    await refused(
      () => seed.call('POST', '/api/v1/prompts/import', { format: 'atrium.prompts.v1', items: [{ command: 'a', name: 'a', content: 'a' }] }, dan),
      403,
      'permission_denied',
    );
    await clearToasts(s);
  });

  await finish(s);
} catch (err) {
  await finish(s, err);
}
