// E2E: what the sidebar hides when the server says no (permissions.md): a user without `features.projects`,
// `chat.delete`, `chat.export` and `chat.import` (PROJ-15: no project request is made at all); then the `projects`
// feature switched off for everyone, admins included (PROJ-14): project chats stay listed and can be taken out.
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { launch, signIn, signOut, shots, axe, finish, seeder, waitFor, sleep } from '../lib.mjs';
import { PANEL, helpers } from './shared.js';

const HERE = path.dirname(fileURLToPath(import.meta.url));
const SHOTS = process.env.ATRIUM_SHOTS || path.resolve(HERE, '../../reports/ar-sidebar-share');
const s = await launch(process.argv[2], { tag: 'sidebar-restricted', out: SHOTS });
const { page } = s;
const h = helpers(s);
const { titles, rowSel, openChatMenu, choose } = h;

const seed = await seeder(s.BASE);
const carol = await seed.user({ name: 'Carol Limited' });
const mine = {};
for (const title of ['Carol two', 'Carol one']) mine[title] = (await seed.call('POST', '/api/v1/chats', { models: ['mock'], title }, carol)).id;
const projectRequests = [];
page.on('request', (r) => {
  if (new URL(r.url()).pathname.startsWith('/api/v1/projects')) projectRequests.push(r.url());
});
const menuIds = () => page.$$eval('[role="menu"] [data-testid]', (els) => els.map((e) => e.dataset.testid));

try {
  await s.step('sign in as a user without projects, delete, export and import', () => signIn(s, carol));

  await s.step('PROJ-15: no Projects section and no project request', async () => {
    await page.waitForSelector(rowSel(mine['Carol one']), { visible: true });
    if (await page.$(`${PANEL} [data-testid="sidebar-projects"]`)) throw new Error('Projects section shown');
    if (projectRequests.length) throw new Error(`project requests: ${projectRequests.join(', ')}`);
    await shots(s, SHOTS, 'sidebar-restricted', { prepare: h.drawerOnPhone });
    await sleep(400);
    await axe(s, 'restricted sidebar');
  });

  await s.step('row menu: no move, no download, no delete; Delete key does nothing', async () => {
    await openChatMenu(mine['Carol one']);
    await page.waitForSelector('[data-testid="sidebar-action-rename"]', { visible: true });
    const items = await menuIds();
    for (const no of ['sidebar-action-move', 'sidebar-action-delete', 'sidebar-action-export-md']) {
      if (items.includes(no)) throw new Error(`${no} offered`);
    }
    await page.keyboard.press('Escape');
    await page.focus(rowSel(mine['Carol one']));
    await page.keyboard.press('Delete');
    await new Promise((r) => setTimeout(r, 300));
    if (await page.$('[data-testid="confirm-dialog-confirm"]')) throw new Error('delete dialog opened');
  });

  await s.step('chats menu and command palette: no import, no export, no new project', async () => {
    await page.click('[data-testid="sidebar-sort"]');
    await page.waitForSelector('[data-testid="sidebar-sort-title"]', { visible: true });
    const items = await menuIds();
    if (items.includes('sidebar-import-open') || items.includes('sidebar-export-all')) throw new Error(`menu: ${items}`);
    await page.keyboard.press('Escape');
    await page.keyboard.down('Control');
    await page.keyboard.press('/');
    await page.keyboard.up('Control');
    await page.waitForSelector('[data-testid="command-palette"]', { visible: true });
    const text = await page.$eval('[data-testid="command-palette"]', (e) => e.innerText);
    for (const no of ['New project', 'Import chats', 'Export all chats']) if (text.includes(no)) throw new Error(`palette offers ${no}`);
    await page.keyboard.press('Escape');
  });

  await s.step('archived page: restore but no delete', async () => {
    await seed.call('PATCH', `/api/v1/chats/${mine['Carol two']}`, { archived: true }, carol);
    await s.goto('/archived', { waitFor: '[data-testid="archived-row"]' });
    if (await page.$('[data-testid="archived-delete"], [data-testid="archived-delete-all"]')) throw new Error('delete offered');
    await page.click('[data-testid="archived-restore"]');
    await waitFor(async () => (await titles('sidebar-chats')).includes('Carol two'), { what: 'restored' });
  });

  await s.step('PROJ-14: projects switched off: project chats stay listed and can be taken out', async () => {
    await signOut(s);
    const p = await seed.project({ name: 'Hidden project' });
    const chat = await seed.chat({ title: 'In a project', projectId: p.id });
    await seed.settings('general', { projectsEnabled: false });
    await signIn(s);
    await waitFor(async () => (await titles('sidebar-chats')).includes('In a project'), { what: 'project chat listed under Chats' });
    if (await page.$(`${PANEL} [data-testid="sidebar-projects"]`)) throw new Error('Projects section shown with the feature off');
    await openChatMenu(chat.id);
    if ((await menuIds()).includes('sidebar-action-move')) throw new Error('move offered with the feature off');
    await choose('sidebar-action-leave-project');
    await waitFor(async () => (await seed.call('GET', `/api/v1/chats/${chat.id}`)).projectId === null, { what: 'taken out of the project' });
    await waitFor(async () => (await titles('sidebar-chats')).includes('In a project'), { what: 'still listed' });
  });
} catch (err) {
  await finish(s, err);
}
await finish(s);
