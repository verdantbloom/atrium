// E2E: projects in the sidebar on Atrium API v1 (admin): create (name clash), subprojects, rename, open/close
// remembered by the server, drag chats in and out, the move dialogs, nesting (and the 8-level limit), instructions and
// knowledge (a file and a knowledge base), a new chat in a project, pinned chats in projects, live changes from
// another device, delete keeping or deleting the chats.
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { launch, signIn, shots, axe, noSidewaysScroll, finish, seeder, waitFor, waitPath, pathOf, retype, waitStill, sleep } from '../lib.mjs';
import { PANEL, helpers, record, importChats } from './shared.js';

const HERE = path.dirname(fileURLToPath(import.meta.url));
const SHOTS = process.env.ATRIUM_SHOTS || path.resolve(HERE, '../../reports/ar-sidebar-share');
const s = await launch(process.argv[2], { tag: 'sidebar-projects', out: SHOTS });
const { page } = s;
const h = helpers(s);
const { titles, rowSel, anyRow, folderSel, folderHead, choose, typeName, openChatMenu, openFolderMenu, drag, pickInDialog } = h;

const seed = await seeder(s.BASE);
const get = (id) => seed.call('GET', `/api/v1/chats/${id}`);
const projects = async () => (await seed.call('GET', '/api/v1/projects')).items;
const projectId = async (name) => (await projects()).find((p) => p.name === name)?.id;
const ids = await importChats(seed, [record('Alpha', 1), record('Beta', 2), record('Gamma', 3), record('Delta', 4)]);
const kb = await seed.knowledgeBase({ name: 'Handbook' });
/** Rows of a project's own chat list. */
const projectTitles = (name) =>
  page.evaluate((sel) => {
    const body = document.querySelector(`${sel} > .sidebar-folder-body`);
    if (!body) return [];
    return [...body.querySelectorAll(':scope > ul.sidebar-list > li.sidebar-row a[data-testid="sidebar-chat"] .sidebar-chat-title')].map((e) => e.textContent);
  }, folderSel(name));

try {
  await s.step('sign in', () => signIn(s));

  let atlas;
  await s.step('PROJ-1/2: create a project; a clashing name is refused in our words', async () => {
    await page.click('[data-testid="sidebar-new-project"]');
    await typeName('Atlas');
    await page.waitForSelector(folderSel('Atlas'), { visible: true });
    atlas = await waitFor(() => projectId('Atlas'), { what: 'Atlas on the server' });
    s.expectHttp(409, /^\/api\/v1\/projects$/, 'POST');
    await page.click('[data-testid="sidebar-new-project"]');
    await typeName('atlas');
    await waitFor(() => page.$eval(`${PANEL} .ui-field-error`, (e) => /already exists/.test(e.textContent)).catch(() => false), { what: 'name clash error' });
    await page.keyboard.press('Escape');
    if ((await projects()).length !== 1) throw new Error('a second project was created');
  });

  await s.step('subproject, rename, open/close remembered across reloads (PROJ-10)', async () => {
    await openFolderMenu('Atlas');
    await choose('sidebar-action-subproject');
    await typeName('Clients');
    await page.waitForSelector(folderSel('Clients'), { visible: true });
    const clients = await waitFor(() => projectId('Clients'), { what: 'Clients on the server' });
    const c = (await projects()).find((p) => p.id === clients);
    if (c.parentId !== atlas || c.depth !== 2) throw new Error(`subproject: ${JSON.stringify(c)}`);
    await openFolderMenu('Clients');
    await choose('sidebar-action-rename');
    await typeName('Clients A');
    await page.waitForSelector(folderSel('Clients A'), { visible: true });
    await waitFor(async () => (await projects()).some((p) => p.name === 'Clients A'), { what: 'renamed on the server' });
    // Close Atlas: remembered by the server, so a reload keeps it closed.
    await page.click(`${folderHead('Atlas')} [data-testid="sidebar-folder-toggle"]`);
    await page.waitForSelector(`${folderSel('Atlas')}[data-open="false"]`);
    await waitFor(async () => (await projects()).find((p) => p.id === atlas).expanded === false, { what: 'closed on the server' });
    await s.navigating(() => page.reload({ waitUntil: 'domcontentloaded' }));
    await page.waitForSelector(`${folderSel('Atlas')}[data-open="false"]`, { visible: true });
    await page.click(`${folderHead('Atlas')} [data-testid="sidebar-folder-toggle"]`);
    await page.waitForSelector(`${folderSel('Atlas')}[data-open="true"]`);
    await page.waitForSelector(folderSel('Clients A'), { visible: true });
  });

  await s.step('PROJ-11: drag a chat into a project and back out; the count follows', async () => {
    await drag(rowSel(ids.Alpha), folderHead('Atlas'));
    await waitFor(async () => (await projectTitles('Atlas')).includes('Alpha'), { what: 'Alpha in Atlas' });
    if ((await titles('sidebar-chats')).includes('Alpha')) throw new Error('Alpha still in Chats');
    await waitFor(async () => (await get(ids.Alpha)).projectId === atlas, { what: 'moved on the server' });
    await waitFor(() => page.$eval(`${folderHead('Atlas')} [data-testid="sidebar-folder-count"]`, (e) => e.textContent.startsWith('1')).catch(() => false), { what: 'count 1' });
    await drag(rowSel(ids.Beta), folderHead('Atlas'));
    await waitFor(async () => (await projectTitles('Atlas')).includes('Beta'), { what: 'Beta in Atlas' });
    // And out again to the Chats section.
    await drag(`${folderSel('Atlas')} a[data-chat-id="${ids.Beta}"]`, `${PANEL} [data-testid="sidebar-chats"]`);
    await waitFor(async () => (await titles('sidebar-chats')).includes('Beta'), { what: 'Beta back in Chats' });
    await waitFor(async () => (await get(ids.Beta)).projectId === null, { what: 'out of the project on the server' });
  });

  await s.step('move a chat with the dialog (keyboard way)', async () => {
    await openChatMenu(ids.Gamma);
    await choose('sidebar-action-move');
    await pickInDialog('Atlas / Clients A');
    await waitFor(async () => (await projectTitles('Clients A')).includes('Gamma'), { what: 'Gamma in Clients A' });
    const clients = await projectId('Clients A');
    await waitFor(async () => (await get(ids.Gamma)).projectId === clients, { what: 'moved on the server' });
  });

  await s.step('Rule 8: a pinned chat in a project is listed in Pinned and in its project', async () => {
    await openChatMenu(ids.Alpha, 'sidebar-projects');
    await choose('sidebar-action-pin');
    await waitFor(async () => (await titles('sidebar-pinned')).includes('Alpha'), { what: 'Alpha pinned' });
    await waitFor(async () => (await projectTitles('Atlas')).includes('Alpha'), { what: 'still in Atlas' });
  });

  await s.step('PROJ-6: nest a project by dragging and with the dialog', async () => {
    await page.click('[data-testid="sidebar-new-project"]');
    await typeName('Zephyr');
    await page.waitForSelector(folderSel('Zephyr'), { visible: true });
    await drag(`${folderHead('Zephyr')} [data-testid="sidebar-folder-toggle"]`, folderHead('Clients A'));
    const zephyr = await waitFor(() => projectId('Zephyr'), { what: 'Zephyr' });
    await waitFor(async () => (await projects()).find((p) => p.id === zephyr).depth === 3, { what: 'Zephyr at depth 3' });
    await page.waitForSelector(`${folderSel('Clients A')} ${folderSel('Zephyr').replace(`${PANEL} `, '')}`, { visible: true });
    // Move Clients A (with Zephyr) to the top level with the dialog: depths follow.
    await openFolderMenu('Clients A');
    await choose('sidebar-action-move');
    await pickInDialog('Top level');
    await waitFor(async () => {
      const all = await projects();
      return all.find((p) => p.name === 'Clients A').depth === 1 && all.find((p) => p.id === zephyr).depth === 2;
    }, { what: 'depths after the move' });
  });

  await s.step('PROJ-4: the 8th level offers no subproject', async () => {
    let parent = null;
    let last;
    for (let i = 1; i <= 8; i++) {
      last = await seed.call('POST', '/api/v1/projects', { name: `Level ${i}`, ...(parent ? { parentId: parent } : {}), expanded: true });
      parent = last.id;
    }
    await page.waitForSelector(folderSel('Level 8'), { visible: true });
    await openFolderMenu('Level 8');
    await page.waitForSelector('[data-testid="sidebar-action-rename"]', { visible: true });
    if (await page.$('[data-testid="sidebar-action-subproject"]')) throw new Error('level 8 offers a subproject');
    await page.keyboard.press('Escape');
    await openFolderMenu('Level 7');
    await page.waitForSelector('[data-testid="sidebar-action-subproject"]', { visible: true });
    await page.keyboard.press('Escape');
    await seed.call('DELETE', `/api/v1/projects/${(await projects()).find((p) => p.name === 'Level 1').id}`);
    await page.waitForSelector(folderSel('Level 1'), { hidden: true });
  });

  await s.step('PROJ-8/9: instructions and knowledge (a file and a knowledge base)', async () => {
    const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'atrium-proj-'));
    const file = path.join(dir, 'style-guide.txt');
    fs.writeFileSync(file, 'Always answer with a table.');
    await openFolderMenu('Atlas');
    await choose('sidebar-action-settings');
    await page.waitForSelector('[data-testid="sidebar-project-dialog"] #sidebar-project-instructions', { visible: true });
    await page.type('#sidebar-project-instructions', 'Use tables.');
    const input = await page.$('[data-testid="sidebar-project-file"]');
    await input.uploadFile(file);
    await waitFor(async () => (await page.$$('[data-testid="sidebar-knowledge-item"]')).length === 1, { what: 'uploaded file listed' });
    await page.select('#sidebar-project-kb', kb.id);
    await waitFor(async () => (await page.$$('[data-testid="sidebar-knowledge-item"]')).length === 2, { what: 'knowledge base listed' });
    await sleep(400);
    await axe(s, 'project dialog');
    await page.click('[data-testid="sidebar-project-save"]');
    await page.waitForSelector('[data-testid="sidebar-project-dialog"]', { hidden: true });
    const p = await waitFor(async () => {
      const x = await seed.call('GET', `/api/v1/projects/${atlas}`);
      return x.instructions === 'Use tables.' && x.knowledge.length === 2 ? x : null;
    }, { what: 'instructions and knowledge on the server' });
    if (p.knowledge[0].type !== 'file' || p.knowledge[0].name !== 'style-guide.txt' || p.knowledge[1].knowledgeBaseId !== kb.id) {
      throw new Error(`knowledge: ${JSON.stringify(p.knowledge)}`);
    }
    await page.waitForSelector(`${folderHead('Atlas')} .sidebar-folder-flag`, { visible: true });
    await shots(s, SHOTS, 'project-dialog', {
      prepare: async (size) => {
        if (await page.$('[data-testid="sidebar-project-dialog"]')) return;
        if (size === '390') await h.openDrawer();
        await openFolderMenu('Atlas');
        await choose('sidebar-action-settings');
        await page.waitForSelector('[data-testid="sidebar-knowledge-item"]', { visible: true });
        await waitStill(s, '[data-testid="sidebar-project-dialog"]');
      },
    });
    // Clearing the instructions removes them.
    if (!(await page.$('[data-testid="sidebar-project-dialog"]'))) {
      await openFolderMenu('Atlas');
      await choose('sidebar-action-settings');
    }
    await page.waitForSelector('#sidebar-project-instructions', { visible: true });
    await retype(s, '#sidebar-project-instructions', ' ');
    await page.click('[data-testid="sidebar-project-save"]');
    await page.waitForSelector('[data-testid="sidebar-project-dialog"]', { hidden: true });
    await waitFor(async () => (await seed.call('GET', `/api/v1/projects/${atlas}`)).instructions === null, { what: 'instructions cleared' });
    fs.rmSync(dir, { recursive: true, force: true });
  });

  await s.step('new chat in a project: created there and opened', async () => {
    await openFolderMenu('Clients A');
    await choose('sidebar-action-new-chat');
    await waitFor(() => /^\/c\//.test(pathOf(s)), { what: 'the new chat opened' });
    const id = pathOf(s).slice(3);
    const chat = await get(id);
    if (chat.projectId !== (await projectId('Clients A'))) throw new Error(`new chat project: ${chat.projectId}`);
    await page.waitForSelector(`${folderSel('Clients A')} a[data-chat-id="${id}"]`, { visible: true });
  });

  await s.step('live: a project made on another device shows up; one deleted there goes', async () => {
    const p = await seed.call('POST', '/api/v1/projects', { name: 'From elsewhere' });
    await page.waitForSelector(folderSel('From elsewhere'), { visible: true, timeout: 5000 });
    await seed.call('DELETE', `/api/v1/projects/${p.id}`);
    await page.waitForSelector(folderSel('From elsewhere'), { hidden: true, timeout: 5000 });
    await s.idle();
    await shots(s, SHOTS, 'projects', { prepare: h.drawerOnPhone });
    await sleep(400);
    await axe(s, 'projects');
    await noSidewaysScroll(s, 'projects');
  });

  await s.step('PROJ-12: delete a project, keeping its chats', async () => {
    await openFolderMenu('Atlas');
    await choose('sidebar-action-delete');
    await page.waitForSelector('[data-testid="sidebar-delete-project"]', { visible: true });
    await choose('confirm-dialog-confirm');
    await page.waitForSelector(folderSel('Atlas'), { hidden: true });
    await waitFor(async () => {
      const a = await get(ids.Alpha);
      return a.projectId === null && a.pinned === true;
    }, { what: 'Alpha out of the project, still pinned' });
    await waitFor(async () => (await titles('sidebar-pinned')).includes('Alpha'), { what: 'Alpha still pinned' });
  });

  await s.step('PROJ-13: delete a project with its chats', async () => {
    await openFolderMenu('Clients A');
    await choose('sidebar-action-delete');
    await page.waitForSelector('[data-testid="sidebar-delete-project"]', { visible: true });
    await page.click('[data-testid="sidebar-delete-project"] [role="switch"], [data-testid="sidebar-delete-project"] input[type="checkbox"]');
    await choose('confirm-dialog-confirm');
    await page.waitForSelector(folderSel('Clients A'), { hidden: true });
    await waitFor(async () => (await get(ids.Gamma).then(() => false, (e) => e.status === 404)), { what: 'Gamma deleted with the project' });
    if (await page.$(anyRow(ids.Gamma))) throw new Error('Gamma still listed');
    if ((await projects()).some((p) => p.name === 'Zephyr')) throw new Error('subproject left behind');
  });
} catch (err) {
  await finish(s, err);
}
await finish(s);
