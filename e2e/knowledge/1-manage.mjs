// Knowledge e2e (1/2), as the admin, on Atrium API v1 (atrium-server spec/features/knowledge.md): create (validation,
// private by default: KB-1), upload with processing status over realtime (KB-11, KB-14), a duplicate refused (KB-12),
// drag and drop, a folder upload (folders recreated, breadcrumbs, deep link), the extracted text, folders (create,
// a taken name: KB-7, rename, move a file: KB-17, delete keeping files and with files: KB-10), search in text (KB-16),
// remove (KB-18), "Try a search" (RAG-1), access (everyone, a person who edits, a group), edit details (KB-5),
// reindex (KB-27), sync with a local folder (KB-19, KB-20), the list (search, filters, sort: KB-4), "Chat with it",
// the command palette, delete (KB-6).
//
//   node e2e/knowledge/1-manage.mjs http://127.0.0.1:22444
import fs from 'node:fs';
import path from 'node:path';
import { axe, finish, launch, noSidewaysScroll, pathOf, seeder, shots, signIn, sleep, waitFor, waitPath } from '../lib.mjs';
import {
  FAILS,
  SHOTS,
  baseFiles,
  dialogClosed,
  dialogOpen,
  dialogText,
  dropFiles,
  expectFiles,
  expectNoText,
  expectText,
  expectToast,
  fileStatus,
  mainText,
  openFolder,
  rowAction,
  shotName,
  tempTree,
  useMockEmbeddings,
  waitReady,
} from './helpers.js';

const s = await launch(process.argv[2], { tag: 'knowledge', out: FAILS });
const { page } = s;
const GUIDE = 'How to brew: grind the beans, add water at 94 degrees. The secret needle is patience.';
const DESKTOP = { width: 1440, height: 900 };

let err;
let kbId;
let syncKbId;
const fileInput = () => page.$('[data-testid="knowledge-file-input"]');

try {
  const seed = await seeder(s.BASE);
  await useMockEmbeddings(seed);
  const me = await seed.call('GET', '/api/v1/me');
  const kim = await seed.user({ name: 'Kim Writer' });
  const writers = await seed.group({ name: 'Kn Writers', memberIds: [me.id] });
  const kb = () => seed.call('GET', `/api/v1/knowledge-bases/${kbId}`);

  await s.step('list page: header, create button, filters', async () => {
    await signIn(s);
    await s.goto('/workspace/knowledge', { waitFor: '[data-testid="knowledge-list-page"]' });
    await s.idle();
    await page.waitForSelector('[data-testid="knowledge-new"]', { visible: true });
    await page.waitForSelector('[data-testid="knowledge-external-new"]', { visible: true });
    await page.waitForSelector('#knowledge-search');
    await expectText(s, /No knowledge bases yet/);
    await shots(s, SHOTS, shotName('empty'));
  });

  await s.step('KB-1 create: a name is required, then a private base (the name is trimmed)', async () => {
    await page.click('[data-testid="knowledge-new"]');
    await dialogOpen(s, 'knowledge-form-dialog');
    await page.click('[data-testid="knowledge-form-save"]');
    await waitFor(async () => /Give it a name/.test(await dialogText(s, 'knowledge-form-dialog')), { what: 'name error' });
    await page.type('#knowledge-name', '  Coffee guide ');
    await page.type('#knowledge-description', 'Brewing notes for the office machine.');
    if (!(await page.$eval('[data-testid="knowledge-create-everyone-none"]', (e) => e.checked))) throw new Error('private is not the default');
    await axe(s, 'create dialog');
    // desktop only: the phone (touch) viewport reloads the page, which closes the dialog
    await shots(s, SHOTS, shotName('create-dialog'), { sizes: [['1440', DESKTOP]] });
    await s.navigating(async () => {
      await page.click('[data-testid="knowledge-form-save"]');
      await waitPath(s, /^\/workspace\/knowledge\/[0-9a-f-]{36}$/);
    });
    kbId = pathOf(s).split('/').pop();
    await page.waitForSelector('[data-testid="knowledge-files"]', { visible: true });
    await expectToast(s, /Created “Coffee guide”/);
    await expectText(s, /No files yet/);
    await expectText(s, /Private/);
    const k = await kb();
    const got = { name: k.name, kind: k.kind, myAccess: k.myAccess, everyone: k.audience?.everyone, files: k.fileCount, embedding: k.embedding };
    const want = { name: 'Coffee guide', kind: 'internal', myAccess: 'owner', everyone: 'none', files: 0, embedding: null };
    if (JSON.stringify(got) !== JSON.stringify(want)) throw new Error(`stored ${JSON.stringify(got)}`);
    await s.idle();
    await axe(s, 'detail empty');
    await noSidewaysScroll(s, 'detail empty');
  });

  await s.step('KB-11 / KB-14 upload two files: progress, then their status follows the server over realtime', async () => {
    await s.frame((f) => f.dir === 'out' && f.type === 'subscribe' && (f.topic === `knowledge:${kbId}` || f.topics?.includes(`knowledge:${kbId}`)), { what: 'subscribed to the base' });
    const since = Date.now();
    const dir = tempTree('up', { 'guide.md': GUIDE, 'roast.txt': 'Light roast for filter, dark roast for espresso.' });
    await (await fileInput()).uploadFile(path.join(dir, 'guide.md'), path.join(dir, 'roast.txt'));
    await page.waitForSelector('[data-testid="knowledge-upload"]', { visible: true });
    await expectFiles(s, ['guide.md', 'roast.txt']);
    // the server tells the open page as each file is read: processing, then ready
    await s.frame((f) => f.event === 'knowledge.file_changed' && f.data?.knowledgeBaseId === kbId && f.data?.status === 'ready', { since, timeout: 30000, what: 'file_changed ready' });
    await waitReady(seed, kbId);
    await waitFor(async () => (await fileStatus(s, 'guide.md')) === 'ready' && (await fileStatus(s, 'roast.txt')) === 'ready', { timeout: 20000, what: 'rows ready' });
    await waitFor(async () => (await page.$eval('[data-testid="knowledge-files-count"]', (e) => e.innerText)) === '2 files', { what: 'count 2' });
    const k = await kb();
    if (k.fileCount !== 2 || !(k.sizeBytes > 0)) throw new Error(`counters ${k.fileCount} ${k.sizeBytes}`);
    const files = await baseFiles(seed, kbId);
    if (!files.every((f) => f.chunkCount > 0)) throw new Error('no chunks');
  });

  await s.step('KB-12 the same content again is refused per file and can be dismissed', async () => {
    s.expectHttp(409, /^\/api\/v1\/files$/, 'POST');
    const dir = tempTree('dup', { 'copy.md': GUIDE });
    await (await fileInput()).uploadFile(path.join(dir, 'copy.md'));
    await waitFor(async () => (await page.$$('[data-testid="knowledge-upload"][data-state="failed"]')).length === 1, { what: 'duplicate failed', timeout: 20000 });
    const text = await page.$eval('[data-testid="knowledge-uploads"]', (e) => e.innerText);
    if (!/already|same/i.test(text)) throw new Error(`upload error: ${text}`);
    await axe(s, 'failed upload');
    await page.screenshot({ path: path.join(SHOTS, `${shotName('upload-failed')}-1440.png`) });
    await page.click('[data-testid="knowledge-upload-dismiss"]');
    await waitFor(async () => !(await page.$('[data-testid="knowledge-upload"]')), { what: 'uploads gone' });
    if ((await baseFiles(seed, kbId)).length !== 2) throw new Error('the duplicate was stored');
    await expectFiles(s, ['guide.md', 'roast.txt']);
  });

  await s.step('drag and drop a file onto the list', async () => {
    await dropFiles(s, [{ name: 'dropped.md', content: 'Descale the machine every month.' }]);
    await expectFiles(s, ['guide.md', 'roast.txt', 'dropped.md']);
    await waitFor(async () => !(await page.$('.knowledge-drop')), { what: 'drop overlay hidden' });
  });

  await s.step('upload a folder: its folders are created, breadcrumbs and the address follow', async () => {
    const dir = tempTree('folder', { 'intro.md': 'Welcome to the handbook.', 'chapters/one.md': 'Chapter one: water quality.' });
    await (await page.$('[data-testid="knowledge-folder-input"]')).uploadFile(dir);
    await expectFiles(s, ['folder', 'guide.md', 'roast.txt', 'dropped.md']);
    await openFolder(s, 'folder');
    await expectFiles(s, ['chapters', 'intro.md']);
    await openFolder(s, 'chapters');
    await expectFiles(s, ['one.md']);
    const crumbs = await page.$eval('[data-testid="knowledge-crumbs"]', (e) => e.innerText.replace(/\s+/g, ' '));
    if (!/All files.*folder.*chapters/.test(crumbs)) throw new Error(`crumbs: ${crumbs}`);
    if (!/[?&]folder=/.test(page.url())) throw new Error('the folder is not in the address');
    // KB-8: the server's breadcrumb agrees
    const folderId = new URL(page.url()).searchParams.get('folder');
    const f = await seed.call('GET', `/api/v1/knowledge-bases/${kbId}/folders/${folderId}`);
    if (f.breadcrumb.map((b) => b.name).join('/') !== 'folder/chapters') throw new Error(`breadcrumb ${JSON.stringify(f.breadcrumb)}`);
    // a reload keeps the folder (deep link)
    await s.navigating(() => page.reload({ waitUntil: 'domcontentloaded' }));
    await page.waitForSelector('[data-testid="knowledge-file"]', { visible: true });
    await expectFiles(s, ['one.md']);
    await axe(s, 'folder');
    await shots(s, SHOTS, shotName('folder'), { prepare: () => page.waitForSelector('[data-testid="knowledge-file"]', { visible: true }) });
    await s.navigating(async () => {
      await page.click('[data-testid="knowledge-crumb-root"]');
      await expectFiles(s, ['folder', 'guide.md', 'roast.txt', 'dropped.md']);
    });
  });

  await s.step('view the extracted text', async () => {
    await rowAction(s, 'knowledge-file', 'guide.md', 'knowledge-file-view');
    await dialogOpen(s, 'knowledge-file-viewer');
    await waitFor(async () => (await page.$eval('[data-testid="knowledge-file-text"]', (e) => e.innerText).catch(() => '')).includes('secret needle'), { what: 'text shown' });
    const href = await page.$eval('[data-testid="knowledge-file-download"]', (e) => e.getAttribute('href'));
    if (!/\/api\/v1\/files\/[0-9a-f-]+\/content/.test(href)) throw new Error(`download link ${href}`);
    await axe(s, 'viewer');
    await page.screenshot({ path: path.join(SHOTS, `${shotName('viewer')}-1440.png`) });
    await page.keyboard.press('Escape');
    await dialogClosed(s, 'knowledge-file-viewer');
  });

  await s.step('KB-7 / KB-17 / KB-10 folders: create, a taken name, rename, move a file in, delete keeping files', async () => {
    await page.click('[data-testid="knowledge-add-menu"]');
    await page.waitForSelector('[data-testid="knowledge-new-folder"]', { visible: true });
    await page.click('[data-testid="knowledge-new-folder"]');
    await dialogOpen(s, 'knowledge-name-dialog');
    await page.type('#knowledge-name-input', 'Archive');
    await page.keyboard.press('Enter');
    await dialogClosed(s, 'knowledge-name-dialog');
    await expectFiles(s, ['Archive', 'folder', 'guide.md', 'roast.txt', 'dropped.md']);

    // a folder name in another letter case is taken (409 knowledge.folder_name_taken)
    s.expectHttp(409, new RegExp(`^/api/v1/knowledge-bases/${kbId}/folders$`), 'POST');
    await page.click('[data-testid="knowledge-add-menu"]');
    await page.waitForSelector('[data-testid="knowledge-new-folder"]', { visible: true });
    await page.click('[data-testid="knowledge-new-folder"]');
    await dialogOpen(s, 'knowledge-name-dialog');
    await page.type('#knowledge-name-input', 'FOLDER');
    await page.click('[data-testid="knowledge-name-save"]');
    await waitFor(async () => /already/i.test(await dialogText(s, 'knowledge-name-dialog')), { what: 'name taken' });
    await page.keyboard.press('Escape');
    await dialogClosed(s, 'knowledge-name-dialog');

    await rowAction(s, 'knowledge-dir', 'Archive', 'knowledge-dir-rename');
    await dialogOpen(s, 'knowledge-name-dialog');
    await page.$eval('#knowledge-name-input', (e) => e.select());
    await page.type('#knowledge-name-input', 'Old notes');
    await page.click('[data-testid="knowledge-name-save"]');
    await dialogClosed(s, 'knowledge-name-dialog');
    await expectFiles(s, ['Old notes', 'folder', 'guide.md', 'roast.txt', 'dropped.md']);

    await rowAction(s, 'knowledge-file', 'roast.txt', 'knowledge-file-move');
    await dialogOpen(s, 'knowledge-move-dialog');
    // every folder of the base, as a tree under "All files" (where it is now)
    await page.waitForSelector('[data-testid="knowledge-move-target"][data-name="Old notes"]', { visible: true });
    const targets = await page.$$eval('[data-testid="knowledge-move-target"]', (els) => els.map((e) => e.dataset.name));
    if (targets.join() !== 'All files,folder,chapters,Old notes') throw new Error(`targets ${targets}`);
    if (!(await page.$eval('[data-testid="knowledge-move-here"]', (e) => e.disabled))) throw new Error('moving to the same folder is offered');
    await page.click('[data-testid="knowledge-move-target"][data-name="Old notes"]');
    await waitFor(async () => !(await page.$eval('[data-testid="knowledge-move-here"]', (e) => e.disabled)), { what: 'Old notes picked' });
    await axe(s, 'move dialog');
    await page.click('[data-testid="knowledge-move-here"]');
    await dialogClosed(s, 'knowledge-move-dialog');
    await expectToast(s, /Moved “roast.txt”/);
    await expectFiles(s, ['Old notes', 'folder', 'guide.md', 'dropped.md']);
    await openFolder(s, 'Old notes');
    await expectFiles(s, ['roast.txt']);
    await s.navigating(async () => {
      await page.click('[data-testid="knowledge-crumb-root"]');
      await expectFiles(s, ['Old notes', 'folder', 'guide.md', 'dropped.md']);
    });

    await rowAction(s, 'knowledge-dir', 'Old notes', 'knowledge-dir-delete');
    await dialogOpen(s, 'knowledge-delete-folder-dialog');
    await axe(s, 'delete folder dialog');
    await page.click('[data-testid="knowledge-delete-folder-keep"]');
    await dialogClosed(s, 'knowledge-delete-folder-dialog');
    await expectFiles(s, ['folder', 'guide.md', 'roast.txt', 'dropped.md']);
  });

  await s.step('KB-10 delete a folder with its files', async () => {
    await rowAction(s, 'knowledge-dir', 'folder', 'knowledge-dir-delete');
    await dialogOpen(s, 'knowledge-delete-folder-dialog');
    await page.click('[data-testid="knowledge-delete-folder-all"]');
    await dialogClosed(s, 'knowledge-delete-folder-dialog');
    await expectFiles(s, ['guide.md', 'roast.txt', 'dropped.md']);
    const names = (await baseFiles(seed, kbId)).map((f) => f.name);
    if (names.some((n) => ['intro.md', 'one.md'].includes(n))) throw new Error('folder files still linked');
  });

  await s.step('KB-16 search files by a word in their text', async () => {
    await waitReady(seed, kbId);
    await page.type('#knowledge-files-search', 'needle');
    await expectFiles(s, ['guide.md']);
    await expectText(s, /Results in every folder/);
    await page.$eval('#knowledge-files-search', (e) => e.select());
    await page.keyboard.press('Backspace');
    await expectFiles(s, ['guide.md', 'roast.txt', 'dropped.md']);
    await page.type('#knowledge-files-search', 'nothing-like-this');
    await expectText(s, /No file matches “nothing-like-this”/);
    await page.$eval('#knowledge-files-search', (e) => e.select());
    await page.keyboard.press('Backspace');
    await expectFiles(s, ['guide.md', 'roast.txt', 'dropped.md']);
  });

  await s.step('KB-18 remove a file', async () => {
    const dropped = (await baseFiles(seed, kbId)).find((f) => f.name === 'dropped.md');
    await rowAction(s, 'knowledge-file', 'dropped.md', 'knowledge-file-remove');
    await page.waitForSelector('[data-testid="confirm-dialog-confirm"]', { visible: true });
    await page.click('[data-testid="confirm-dialog-confirm"]');
    await expectToast(s, /Removed “dropped.md”/);
    await expectFiles(s, ['guide.md', 'roast.txt']);
    // linked nowhere else, the file itself is gone
    const gone = await seed.call('GET', `/api/v1/files/${dropped.fileId}`).then(() => false, (e) => e.status === 404);
    if (!gone) throw new Error('the removed file still exists');
    await axe(s, 'files');
    await shots(s, SHOTS, shotName('detail'), { prepare: () => page.waitForSelector('[data-testid="knowledge-file"]', { visible: true }) });
    await noSidewaysScroll(s, 'detail');
  });

  await s.step('RAG-1 try a search: the passage with the words comes first, with its file and score', async () => {
    await page.click('#knowledge-tab-search');
    await page.waitForSelector('#knowledge-query-input', { visible: true });
    await page.type('#knowledge-query-input', 'How to brew: grind the beans, add water at 94 degrees. The secret needle is patience.');
    await page.click('[data-testid="knowledge-query-run"]');
    await page.waitForSelector('[data-testid="knowledge-hit"]', { visible: true, timeout: 20000 });
    const first = await page.$eval('[data-testid="knowledge-hit"]', (e) => e.innerText);
    if (!/guide\.md/.test(first) || !/secret needle/.test(first)) throw new Error(`first hit: ${first}`);
    if (!(await page.$('[data-testid="knowledge-hit-score"]'))) throw new Error('no score');
    await axe(s, 'try a search');
    await shots(s, SHOTS, shotName('query'), { prepare: () => page.waitForSelector('#knowledge-query-input', { visible: true }) });
    await page.click('#knowledge-tab-files');
    await page.waitForSelector('[data-testid="knowledge-file"]', { visible: true });
  });

  await s.step('access: everyone can read, a person can edit, a group can read', async () => {
    await page.click('[data-testid="knowledge-access"]');
    await dialogOpen(s, 'knowledge-access-dialog');
    await waitFor(async () => /Not shared with anyone yet/.test(await dialogText(s, 'knowledge-access-dialog')), { what: 'empty access' });
    await page.click('[data-testid="knowledge-access-everyone-read"]');
    await page.type('#knowledge-access-people', 'Kim W');
    await waitFor(async () => (await dialogText(s, 'knowledge-access-dialog')).includes(kim.email), { what: 'Kim found' });
    await page.click('[data-testid="knowledge-access-candidate"]');
    await page.type('#knowledge-access-people', 'Kn Wri');
    await waitFor(async () => (await page.$$eval('[data-testid="knowledge-access-candidate"]', (els) => els.map((e) => e.innerText).join())).includes('Kn Writers'), { what: 'group found' });
    await page.click('[data-testid="knowledge-access-candidate"]');
    await waitFor(async () => (await page.$$('[data-testid="knowledge-grantee"]')).length === 2, { what: 'two grantees' });
    const kimRow = await waitFor(async () => {
      for (const h of await page.$$('[data-testid="knowledge-grantee"]')) if ((await h.evaluate((e) => e.innerText)).includes('Kim Writer')) return h;
      return null;
    });
    await (await kimRow.$('select')).select('write');
    await axe(s, 'access dialog');
    await page.screenshot({ path: path.join(SHOTS, `${shotName('access')}-1440.png`) });
    await page.click('[data-testid="knowledge-access-save"]');
    await dialogClosed(s, 'knowledge-access-dialog');
    await expectToast(s, /Access updated/);
    await expectText(s, /Everyone/);
    const k = await kb();
    const got = k.access.grants.map((g) => `${g.principalType}:${g.principalId}:${g.level}`).sort();
    const want = [`user:${kim.id}:write`, `group:${writers.id}:read`].sort();
    if (k.access.everyone !== 'read' || got.join() !== want.join()) throw new Error(`access ${JSON.stringify(k.access)}`);
    // reopened, it shows the stored state with names
    await page.click('[data-testid="knowledge-access"]');
    await dialogOpen(s, 'knowledge-access-dialog');
    await waitFor(async () => {
      const t = await dialogText(s, 'knowledge-access-dialog');
      return t.includes('Kim Writer') && t.includes('Kn Writers');
    }, { what: 'names loaded' });
    await page.keyboard.press('Escape');
    await dialogClosed(s, 'knowledge-access-dialog');
  });

  await s.step('KB-5 edit details: the version grows; a stale save is refused', async () => {
    const before = (await kb()).version;
    await page.click('[data-testid="knowledge-menu"]');
    await page.waitForSelector('[data-testid="knowledge-edit"]', { visible: true });
    await page.click('[data-testid="knowledge-edit"]');
    await dialogOpen(s, 'knowledge-form-dialog');
    if ((await page.$eval('#knowledge-name', (e) => e.value)) !== 'Coffee guide') throw new Error('name field');
    await page.$eval('#knowledge-name', (e) => e.select());
    await page.type('#knowledge-name', 'Coffee handbook');
    await page.click('[data-testid="knowledge-form-save"]');
    await dialogClosed(s, 'knowledge-form-dialog');
    await waitFor(async () => (await page.$eval('[data-testid="knowledge-name"]', (e) => e.innerText)) === 'Coffee handbook', { what: 'renamed' });
    const k = await kb();
    if (k.name !== 'Coffee handbook' || k.version !== before + 1 || k.access.grants.length !== 2) throw new Error(`after edit: ${k.name} v${k.version}`);
    // someone else saves in between: 412, and the dialog offers their version
    await page.click('[data-testid="knowledge-menu"]');
    await page.waitForSelector('[data-testid="knowledge-edit"]', { visible: true });
    await page.click('[data-testid="knowledge-edit"]');
    await dialogOpen(s, 'knowledge-form-dialog');
    await seed.call('PATCH', `/api/v1/knowledge-bases/${kbId}`, { description: 'Changed elsewhere.' });
    s.expectHttp(412, new RegExp(`^/api/v1/knowledge-bases/${kbId}$`), 'PATCH');
    await page.type('#knowledge-description', ' More.');
    await page.click('[data-testid="knowledge-form-save"]');
    await page.waitForSelector('[data-testid="knowledge-form-reload"]', { visible: true });
    if ((await kb()).description !== 'Changed elsewhere.') throw new Error('the stale save overwrote the change');
    await page.click('[data-testid="knowledge-form-reload"]');
    await dialogClosed(s, 'knowledge-form-dialog');
    await waitFor(async () => (await page.$eval('[data-testid="knowledge-description"]', (e) => e.innerText)) === 'Changed elsewhere.', { what: 'their version shown' });
  });

  await s.step('KB-27 reindex the base', async () => {
    await page.click('[data-testid="knowledge-menu"]');
    await page.waitForSelector('[data-testid="knowledge-reindex"]', { visible: true });
    await page.click('[data-testid="knowledge-reindex"]');
    await expectToast(s, /Reindex|reading|again/i);
    await waitReady(seed, kbId);
  });

  await s.step('KB-19 / KB-20 sync with a folder: first sync, then changes, then nothing to do', async () => {
    syncKbId = (await seed.knowledgeBase({ name: 'Synced docs', description: 'Mirrors a folder' })).id;
    const dir = tempTree('project-docs', { 'readme.md': 'Read me first.', 'notes/setup.md': 'Install the tools.', '.hidden': 'skip me' });
    await s.goto(`/workspace/knowledge/${syncKbId}`, { waitFor: '[data-testid="knowledge-files"]' });
    await s.idle();
    const sync = async () => {
      await page.click('[data-testid="knowledge-menu"]');
      await page.waitForSelector('[data-testid="knowledge-sync"]', { visible: true });
      const [chooser] = await Promise.all([page.waitForFileChooser(), page.click('[data-testid="knowledge-sync"]')]);
      await chooser.accept([dir]);
      await dialogOpen(s, 'knowledge-sync-dialog');
    };
    await sync();
    await waitFor(async () => /2 new/.test(await dialogText(s, 'knowledge-sync-dialog')), { what: 'first plan' });
    await axe(s, 'sync review');
    await page.click('[data-testid="knowledge-sync-apply"]');
    await waitFor(async () => /2 added, 0 updated, 0 removed/.test(await dialogText(s, 'knowledge-sync-dialog')), { what: 'first sync done', timeout: 30000 });
    await page.click('[data-testid="knowledge-sync-close"]');
    await dialogClosed(s, 'knowledge-sync-dialog');
    await expectFiles(s, ['notes', 'readme.md']);

    // change one file, remove one, rename one... the next sync sends only those
    fs.writeFileSync(path.join(dir, 'readme.md'), 'Read me first. Updated.');
    fs.rmSync(path.join(dir, 'notes'), { recursive: true });
    fs.writeFileSync(path.join(dir, 'changelog.md'), 'Version 2.');
    await sync();
    await waitFor(async () => /1 new, 1 changed, 1 removed/.test(await dialogText(s, 'knowledge-sync-dialog')), { what: 'second plan' });
    await page.screenshot({ path: path.join(SHOTS, `${shotName('sync-review')}-1440.png`) });
    await page.click('[data-testid="knowledge-sync-apply"]');
    await waitFor(async () => /1 added, 1 updated, 1 removed/.test(await dialogText(s, 'knowledge-sync-dialog')), { what: 'second sync done', timeout: 30000 });
    await page.click('[data-testid="knowledge-sync-close"]');
    await dialogClosed(s, 'knowledge-sync-dialog');
    await expectFiles(s, ['changelog.md', 'readme.md']);
    const files = await baseFiles(seed, syncKbId);
    if (files.length !== 2) throw new Error(`synced base has ${files.length} files`);
    const readme = files.find((f) => f.name === 'readme.md');
    const text = await seed.call('GET', `/api/v1/files/${readme.fileId}/text`);
    if (!/Updated/.test(JSON.stringify(text))) throw new Error('readme not updated');
    await sync();
    await waitFor(async () => /Already in sync/.test(await dialogText(s, 'knowledge-sync-dialog')), { what: 'nothing to do' });
    await page.click('[data-testid="knowledge-sync-close"]');
    await dialogClosed(s, 'knowledge-sync-dialog');
  });

  await s.step('KB-4 list: search, filters, sort, cards', async () => {
    await s.goto('/workspace/knowledge', { waitFor: '[data-testid="knowledge-card"]' });
    await s.idle();
    await expectText(s, /Coffee handbook/);
    await expectText(s, /Synced docs/);
    const card = await page.$$eval('[data-testid="knowledge-card"]', (els) => els.find((e) => e.innerText.includes('Coffee handbook'))?.innerText || '');
    if (!/2 files/.test(card) || !/Everyone/.test(card)) throw new Error(`card: ${card}`);
    const titles = () => page.$$eval('[data-testid="knowledge-card"] .knowledge-card-title', (els) => els.map((e) => e.innerText));
    await page.type('#knowledge-search', 'elsewhere');
    await waitFor(async () => JSON.stringify(await titles()) === '["Coffee handbook"]', { what: 'search by description' });
    await page.$eval('#knowledge-search', (e) => e.select());
    await page.type('#knowledge-search', 'zzz-no-such-base');
    await expectText(s, /No knowledge base matches “zzz-no-such-base”/);
    await page.$eval('#knowledge-search', (e) => e.select());
    await page.keyboard.press('Backspace');
    await page.waitForSelector('[data-testid="knowledge-card"]', { visible: true });
    await page.select('#knowledge-sort', 'name');
    await waitFor(async () => JSON.stringify(await titles()) === '["Coffee handbook","Synced docs"]', { what: 'sorted by name' });
    await page.select('#knowledge-ownership', 'shared');
    await waitFor(async () => !(await mainText(s)).includes('Coffee handbook'), { what: 'shared with me hides my own' });
    await page.select('#knowledge-ownership', 'mine');
    await expectText(s, /Coffee handbook/);
    await page.select('#knowledge-ownership', 'all');
    await s.idle();
    await axe(s, 'list');
    await shots(s, SHOTS, shotName('list'), { prepare: () => page.waitForSelector('[data-testid="knowledge-card"]', { visible: true }) });
    await noSidewaysScroll(s, 'list');
  });

  await s.step('chat with it: the composer gets the knowledge base', async () => {
    await s.goto(`/workspace/knowledge/${kbId}`, { waitFor: '[data-testid="knowledge-chat"]' });
    await s.idle();
    await s.navigating(async () => {
      await page.click('[data-testid="knowledge-chat"]');
      await waitPath(s, /^\/$/);
    });
    await waitFor(async () => (await page.$eval('[data-testid="composer-attachments"]', (e) => e.innerText).catch(() => '')).includes('Coffee handbook'), { what: 'the base attached' });
    await s.idle();
    await page.screenshot({ path: path.join(SHOTS, `${shotName('chat-handoff')}-1440.png`) });
  });

  await s.step('command palette: new knowledge base', async () => {
    await page.keyboard.down('Control');
    await page.keyboard.press('/');
    await page.keyboard.up('Control');
    await page.waitForSelector('[data-testid="command-palette"]', { visible: true });
    await page.keyboard.type('new knowledge');
    await sleep(200);
    await s.navigating(async () => {
      await page.keyboard.press('Enter');
      await dialogOpen(s, 'knowledge-form-dialog');
    });
    if (pathOf(s) !== '/workspace/knowledge') throw new Error(`palette went to ${pathOf(s)}`);
    await page.keyboard.press('Escape');
    await dialogClosed(s, 'knowledge-form-dialog');
  });

  await s.step('KB-6 delete a knowledge base: its only-there files go too', async () => {
    const files = await baseFiles(seed, syncKbId);
    await s.goto(`/workspace/knowledge/${syncKbId}`, { waitFor: '[data-testid="knowledge-menu"]' });
    await s.idle();
    await page.click('[data-testid="knowledge-menu"]');
    await page.waitForSelector('[data-testid="knowledge-delete"]', { visible: true });
    await page.click('[data-testid="knowledge-delete"]');
    await page.waitForSelector('[data-testid="confirm-dialog-confirm"]', { visible: true });
    await expectText(s, /Files are removed from it, and models that used it lose access/).catch(async () => {
      if (!/models that used it lose access/.test(await page.evaluate(() => document.body.innerText))) throw new Error('no warning');
    });
    await sleep(250);
    await axe(s, 'delete confirm');
    await s.navigating(async () => {
      await page.click('[data-testid="confirm-dialog-confirm"]');
      await waitPath(s, /^\/workspace\/knowledge$/);
    });
    await expectToast(s, /Deleted “Synced docs”/);
    await expectNoText(s, /Synced docs/);
    for (const f of files) {
      if (await seed.call('GET', `/api/v1/files/${f.fileId}`).then(() => true, (e) => (e.status === 404 ? false : Promise.reject(e)))) throw new Error(`${f.name} survived`);
    }
    // its page now says so
    s.expectHttp(404, new RegExp(`^/api/v1/knowledge-bases/${syncKbId}`), 'GET');
    await s.goto(`/workspace/knowledge/${syncKbId}`, { waitFor: '.ui-empty' });
    await expectText(s, /Knowledge base not found/);
    await axe(s, 'missing');
    await shots(s, SHOTS, shotName('missing'), { prepare: () => page.waitForSelector('.ui-empty', { visible: true }) });
  });

} catch (e) {
  err = e;
}
await finish(s, err);
