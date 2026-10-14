// memories-voice e2e, part 1: Settings › Personalisation on atrium-server (features/memories.md).
//   - "Use memories in chats" is stored as `memoriesEnabled`
//   - MEM-1/2/4: add memories (about you / context; the group tidied); a bad group is refused on its field
//   - MEM-9/10/11/12: server-side search (two letters at least), kind, source and group filters, counts per kind
//   - MEM-7: editing a model's memory makes it yours; MEM-23: a memory a model saves in a chat appears live, with its
//     model and a link to the chat
//   - MEM-19/20: "Try a message" shows which memories a message would get
//   - MEM-13: delete one, then all of them with the count
//   - MEM-15: without `features.memories` the tab says so
//
//   node e2e/memories-voice/1-memories.mjs http://127.0.0.1:22450
import { axe, finish, launch, noSidewaysScroll, seeder, signIn, signOut, waitFor } from '../lib.mjs';
import { choose, expectText, expectToast, fill, flip, shotsKeep, toggleState } from '../auth-screens/lib/util.mjs';
import { confirm, openTab } from '../settings-account/helpers.js';

const s = await launch(process.argv[2], { tag: 'memories-voice/memories' });
const { page } = s;
const seed = await seeder(s.BASE);
const memories = () => page.evaluate(async () => (await (await fetch('/api/v1/memories?limit=100')).json()).items);
const shown = () => page.$$eval('[data-testid="memory-content"]', (els) => els.map((e) => e.textContent));

const editorOpen = () => page.$('[data-testid="memory-editor"]');

async function addMemory(content, { kind, group } = {}, { expectClose = true } = {}) {
  await waitFor(async () => !(await editorOpen()), { what: 'no editor open' });
  await page.click('[data-testid="memories-add"]');
  await page.waitForSelector('[data-testid="memory-editor"] #memory-content', { visible: true });
  await page.type('#memory-content', content);
  if (kind) await choose(page, 'memory-kind', kind);
  if (group) await page.type('#memory-group', group);
  await page.click('[data-testid="memory-editor-save"]');
  if (expectClose) await waitFor(async () => !(await editorOpen()), { what: 'the editor closes after saving' });
}

try {
  await seed.shareModels();
  const mia = await seed.user({ name: 'Mia Memory' });

  await s.step('an empty list, and "Use memories in chats" is stored', async () => {
    await signIn(s, mia);
    await openTab(s, 'personalization', '[data-testid="memories-list-card"]');
    await expectText(page, /No memories yet/);
    if ((await toggleState(page, 'Use memories in chats')).on) throw new Error('on by default');
    await flip(page, 'Use memories in chats');
    await waitFor(async () => (await page.evaluate(async () => (await fetch('/api/v1/me/settings')).json())).memoriesEnabled === true, { what: 'memoriesEnabled' });
  });

  await s.step('MEM-1/2/4: memories are added, the group is tidied', async () => {
    await addMemory('  I work on the payments team  ', { kind: 'about_you' });
    await expectToast(page, /Memory saved/);
    await addMemory('Project Nimbus ships in May', { group: '  work / projects/ ' });
    await waitFor(async () => (await shown()).length === 2, { what: '2 memories' });
    await addMemory('Workshop on Friday', { group: 'workshop' });
    await addMemory('Plant the tomatoes', { group: 'home' });
    await waitFor(async () => (await shown()).length === 4, { what: '4 memories' });
    const stored = await memories();
    const team = stored.find((m) => m.content === 'I work on the payments team');
    if (!team || team.kind !== 'about_you' || team.source !== 'manual' || team.group !== null) throw new Error(`MEM-1: ${JSON.stringify(team)}`);
    const nimbus = stored.find((m) => m.content.startsWith('Project Nimbus'));
    if (nimbus.kind !== 'context' || nimbus.group !== 'work/projects') throw new Error(`MEM-2/4: ${JSON.stringify(nimbus)}`);
    await expectText(page, /4 memories · 1 about you · 3 context/);
  });

  await s.step('MEM-4: a group with an empty part is refused on its field', async () => {
    await addMemory('Something', { group: 'a//b' }, { expectClose: false });
    await expectText(page, /empty parts/);
    await page.click('[data-testid="memory-editor-cancel"]');
    await waitFor(async () => !(await editorOpen()), { what: 'editor closed' });
  });

  await s.step('MEM-9: search on the server, two letters at least', async () => {
    await page.type('#memories-search', 'p');
    await expectText(page, /Type at least two letters/);
    await fill(page, '#memories-search', 'proj nim');
    await waitFor(async () => JSON.stringify(await shown()) === '["Project Nimbus ships in May"]', { what: 'search result' });
    await fill(page, '#memories-search', 'zebra');
    await page.waitForSelector('[data-testid="memories-no-match"]', { visible: true });
    await fill(page, '#memories-search', '');
    await waitFor(async () => (await shown()).length === 4, { what: 'all again' });
  });

  await s.step('MEM-10/11: group and kind filters', async () => {
    await choose(page, 'memories-filter-group', 'work');
    await waitFor(async () => JSON.stringify(await shown()) === '["Project Nimbus ships in May"]', { what: 'work includes work/projects, not workshop' });
    await choose(page, 'memories-filter-group', '');
    await choose(page, 'memories-filter-kind', 'about_you');
    await waitFor(async () => JSON.stringify(await shown()) === '["I work on the payments team"]', { what: 'about you only' });
    await choose(page, 'memories-filter-kind', '');
    await waitFor(async () => (await shown()).length === 4, { what: 'all again' });
    await shotsKeep(s, 'memories');
    await axe(s, 'memories');
    await noSidewaysScroll(s, 'memories');
  });

  await s.step('MEM-23: a memory a model saves in a chat appears live, with its chat', async () => {
    const chat = await seed.call('POST', '/api/v1/chats', { models: ['mock-tools'] }, mia);
    const res = await seed.call('POST', `/api/v1/chats/${chat.id}/messages`, { parentId: null, content: 'remember this', models: ['mock-tools'], toolIds: ['builtin:memory_save'] }, mia);
    await seed.waitRun(res.run.id, mia);
    await waitFor(async () => (await shown()).length === 5, { what: 'the model memory, live', timeout: 15000 });
    await page.waitForSelector('[data-testid="memory-source"]', { visible: true });
    const src = await page.$eval('[data-testid="memory-source"]', (e) => e.textContent);
    if (!/Saved by/.test(src)) throw new Error(`source: ${src}`);
    const href = await page.$eval('[data-testid="memory-chat"]', (e) => e.getAttribute('href'));
    if (href !== `/c/${chat.id}`) throw new Error(`chat link ${href}`);
    await choose(page, 'memories-filter-source', 'model');
    await waitFor(async () => (await shown()).length === 1, { what: 'source=model' });
    await choose(page, 'memories-filter-source', '');
  });

  await s.step('MEM-7: editing a model\'s memory makes it yours', async () => {
    await waitFor(async () => (await shown()).length === 5, { what: 'all again' });
    const item = await page.$('[data-testid="memory-source"]');
    const row = await item.evaluateHandle((e) => e.closest('[data-testid="memory"]'));
    await (await row.$('[data-testid="memory-edit"]')).click();
    await page.waitForSelector('#memory-content', { visible: true });
    await fill(page, '#memory-content', 'My project is called Nimbus');
    await page.click('[data-testid="memory-editor-save"]');
    await expectToast(page, /Memory updated/);
    await waitFor(async () => !(await editorOpen()), { what: 'editor closed' });
    await waitFor(async () => (await memories()).some((m) => m.content === 'My project is called Nimbus' && m.source === 'manual' && m.sourceChatId === null), { what: 'manual now' });
    await waitFor(async () => !(await page.$('[data-testid="memory-source"]')), { what: 'no model mark' });
  });

  await s.step('MEM-19/20: "Try a message" shows the memories a message would get', async () => {
    await page.type('#memories-check-text', 'when does Nimbus ship');
    await page.click('[data-testid="memories-check-run"]');
    await page.waitForSelector('[data-testid="memories-check-result"]', { visible: true });
    const items = await page.$$eval('[data-testid="memories-check-result"] li', (els) => els.map((e) => e.innerText));
    if (!/payments team/.test(items[0]) || !/Always included/.test(items[0])) throw new Error(`first: ${items[0]}`);
    if (!items.some((t) => /Nimbus ships/.test(t) && /Shares words/.test(t))) throw new Error(`keyword match: ${items}`);
    await expectText(page, /Matched by words/);
  });

  await s.step('MEM-13: delete one, then all (with the count)', async () => {
    const first = await page.$('[data-testid="memory"] [data-testid="memory-delete"]');
    await first.click();
    await expectToast(page, /Memory deleted/);
    await waitFor(async () => (await memories()).length === 4, { what: '4 left' });
    await waitFor(async () => /Delete all memories \(4\)/.test(await page.$eval('[data-testid="memories-clear"]', (e) => e.textContent)), { what: 'count on the button' });
    const since = Date.now();
    await page.click('[data-testid="memories-clear"]');
    await expectText(page, /All 4 memories are removed/);
    await confirm(s);
    await expectToast(page, /All memories deleted/);
    await s.frame((f) => f.event === 'memories.cleared' && f.data?.deletedCount === 4, { since, what: 'memories.cleared' });
    await expectText(page, /No memories yet/);
    if ((await memories()).length !== 0) throw new Error('not empty');
  });

  await s.step('MEM-15: without features.memories the tab says so', async () => {
    await s.goto('/', { waitFor: '[data-testid="user-menu"]' });
    await signOut(s);
    const group = await seed.call('GET', '/api/v1/permissions/defaults');
    await seed.call('PATCH', '/api/v1/permissions/defaults', { permissions: { 'features.memories': false } }, undefined, { headers: { 'If-Match': `"${group.version}"` } });
    await signIn(s, mia);
    await openTab(s, 'personalization', '[data-testid="memories"]');
    await expectText(page, /hasn't enabled memories for your account/);
    if (await page.$('[data-testid="memories-list-card"]')) throw new Error('the list is shown');
    if (!(await toggleState(page, 'Use memories in chats')).disabled) throw new Error('the toggle is enabled');
    await shotsKeep(s, 'memories-denied');
  });

  await finish(s);
} catch (err) {
  await finish(s, err);
}
