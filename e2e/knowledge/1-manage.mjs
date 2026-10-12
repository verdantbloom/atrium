// Knowledge e2e (admin): create (validation), list, search and filters, files (upload, processing status, refused and
// failed uploads with retry/dismiss, drag and drop, folder upload, folders, breadcrumbs, move, rename, delete with or
// without files, search in text, view extracted text, remove), folder sync (first sync, then changes), access
// (everyone, a person with edit access, a group), edit details, "Chat with it" into the composer, delete.
//
//   node e2e/knowledge/1-manage.mjs http://127.0.0.1:21300
// Screenshots go to $ATRIUM_SHOTS (default reports/atrium-knowledge).
import fs from 'node:fs';
import path from 'node:path';
import { api, apiToken, axe, finish, launch, noSidewaysScroll, pathOf, shots, signIn, sleep, waitFor, waitPath } from '../lib.mjs';
import {
  SHOTS,
  dialogClosed,
  dialogOpen,
  dialogText,
  dropFiles,
  expectFiles,
  expectNoText,
  expectText,
  expectToast,
  fileNames,
  folderNames,
  mainText,
  openFolder,
  rowAction,
  tempTree,
} from './helpers.js';

const s = await launch(process.argv[2], { tag: 'knowledge', out: SHOTS });
const { page } = s;
const BASE = s.BASE;

const KIM = { name: 'Kim Writer', email: 'kn-kim@atrium.test', password: 'kim-pass-1' };
const GUIDE = 'How to brew: grind the beans, add water at 94 degrees. The secret needle is patience.';

let admin;
let kimId;
let groupId;
let kbId;
let syncKbId;

const kbUrl = () => `/workspace/knowledge/${kbId}`;
const fileInput = () => page.$('[data-testid="knowledge-file-input"]');

try {
  await s.step('seed: a person and a group to share with', async () => {
    admin = await apiToken(BASE);
    kimId = (await api(BASE, admin, 'POST', '/api/v1/auths/add', { ...KIM, role: 'user' })).id;
    groupId = (await api(BASE, admin, 'POST', '/api/v1/groups/create', { name: 'Kn Writers', description: 'People who write the docs' })).id;
    await signIn(s);
  });

  await s.step('list page: header, create button, filters', async () => {
    await s.goto('/workspace/knowledge', { waitFor: '[data-testid="knowledge-list-page"]' });
    await s.idle();
    await page.waitForSelector('[data-testid="knowledge-new"]', { visible: true });
    await page.waitForSelector('[data-testid="knowledge-external-new"]', { visible: true });
    await page.waitForSelector('#knowledge-search');
    // The sidebar's Workspace tab links here.
    const sidebar = await page.$eval('[data-testid="sidebar"]', (e) => e.innerText);
    if (!/Workspace/i.test(sidebar)) throw new Error('no Workspace tab in the sidebar');
  });

  await s.step('create: name is required, then a private base', async () => {
    await page.click('[data-testid="knowledge-new"]');
    await dialogOpen(s, 'knowledge-form-dialog');
    await page.click('[data-testid="knowledge-form-save"]');
    await waitFor(async () => /Give it a name/.test(await dialogText(s, 'knowledge-form-dialog')), { what: 'name error' });
    await page.type('#knowledge-name', 'Coffee guide');
    await page.type('#knowledge-description', 'Brewing notes for the office machine.');
    const privateChecked = await page.$eval('[data-testid="knowledge-create-private"]', (e) => e.checked);
    if (!privateChecked) throw new Error('private is not the default');
    await axe(s, 'create dialog');
    await shots(s, SHOTS, 'create-dialog', {
      prepare: async () => {
        if (!(await page.$('[data-testid="knowledge-form-dialog"]'))) {
          await page.waitForSelector('[data-testid="knowledge-new"]', { visible: true });
          await page.click('[data-testid="knowledge-new"]');
          await dialogOpen(s, 'knowledge-form-dialog');
          await page.type('#knowledge-name', 'Coffee guide');
          await page.type('#knowledge-description', 'Brewing notes for the office machine.');
        }
        await sleep(250);
      },
    });
    if (!(await page.$('[data-testid="knowledge-form-dialog"]'))) {
      await page.waitForSelector('[data-testid="knowledge-new"]', { visible: true });
      await page.click('[data-testid="knowledge-new"]');
      await dialogOpen(s, 'knowledge-form-dialog');
      await page.type('#knowledge-name', 'Coffee guide');
      await page.type('#knowledge-description', 'Brewing notes for the office machine.');
    }
    await s.navigating(async () => {
      await page.click('[data-testid="knowledge-form-save"]');
      await waitPath(s, /^\/workspace\/knowledge\/[0-9a-f-]{36}$/);
    });
    kbId = pathOf(s).split('/').pop();
    await page.waitForSelector('[data-testid="knowledge-files"]', { visible: true });
    await expectToast(s, /Created “Coffee guide”/);
    await expectText(s, /No files yet/);
    await expectText(s, /Private/);
    const kb = await api(BASE, admin, 'GET', `/api/v1/knowledge/${kbId}`);
    if (kb.name !== 'Coffee guide' || kb.description !== 'Brewing notes for the office machine.' || kb.access_grants.length !== 0) {
      throw new Error(`stored: ${JSON.stringify(kb)}`);
    }
    await s.idle();
    await axe(s, 'detail empty');
    await shots(s, SHOTS, 'detail-empty', { prepare: () => page.waitForSelector('[data-testid="knowledge-files"]', { visible: true }) });
    await noSidewaysScroll(s, 'detail empty');
  });

  await s.step('upload two files: progress, processing, then listed', async () => {
    const dir = tempTree('up', { 'guide.md': GUIDE, 'roast.txt': 'Light roast for filter, dark roast for espresso.' });
    await (await fileInput()).uploadFile(path.join(dir, 'guide.md'), path.join(dir, 'roast.txt'));
    await page.waitForSelector('[data-testid="knowledge-upload"]', { visible: true });
    await expectFiles(s, ['guide.md', 'roast.txt']);
    await waitFor(async () => (await page.$eval('[data-testid="knowledge-files-count"]', (e) => e.innerText)) === '2 files', { what: 'count 2' });
    const files = await api(BASE, admin, 'GET', `/api/v1/knowledge/${kbId}/files`);
    if (files.total !== 2) throw new Error(`server has ${files.total} files`);
  });

  await s.step('a refused upload and a failed one: retry and dismiss', async () => {
    // An empty file is refused at upload (400); the same text twice fails while processing.
    s.expectHttp(400, /^\/api\/v1\/files\/$/, 'POST');
    const dir = tempTree('bad', { 'empty.txt': '', 'copy.md': GUIDE });
    await (await fileInput()).uploadFile(path.join(dir, 'empty.txt'));
    await waitFor(async () => /The content provided is empty/.test(await page.$eval('[data-testid="knowledge-uploads"]', (e) => e.innerText).catch(() => '')), { what: 'empty refused' });
    await page.click('[data-testid="knowledge-upload-retry"]');
    await waitFor(async () => (await page.$$('[data-testid="knowledge-upload"][data-state="failed"]')).length === 1, { what: 'failed again' });
    await (await fileInput()).uploadFile(path.join(dir, 'copy.md'));
    await waitFor(async () => /Duplicate content/i.test(await page.$eval('[data-testid="knowledge-uploads"]', (e) => e.innerText).catch(() => '')), { what: 'duplicate failed', timeout: 20000 });
    await axe(s, 'failed uploads');
    await page.screenshot({ path: path.join(SHOTS, 'upload-failed-1440.png') });
    // Dismissing the failed one deletes the stored file nobody uses.
    const failedId = await waitFor(async () => {
      const list = await api(BASE, admin, 'GET', '/api/v1/files/?content=false');
      return list.items.find((f) => f.filename === 'copy.md' && f.data?.status === 'failed')?.id;
    }, { what: 'failed file on the server' });
    for (const b of await page.$$('[data-testid="knowledge-upload-dismiss"]')) await b.click();
    await waitFor(async () => !(await page.$('[data-testid="knowledge-upload"]')), { what: 'uploads gone' });
    await waitFor(async () => !(await api(BASE, admin, 'GET', '/api/v1/files/?content=false')).items.some((f) => f.id === failedId), { what: 'failed file deleted' });
    await expectFiles(s, ['guide.md', 'roast.txt']);
  });

  await s.step('drag and drop a file onto the list', async () => {
    await dropFiles(s, [{ name: 'dropped.md', content: 'Descale the machine every month.' }]);
    await expectFiles(s, ['guide.md', 'roast.txt', 'dropped.md']);
    await waitFor(async () => !(await page.$('.knowledge-drop')), { what: 'drop overlay hidden' });
  });

  await s.step('upload a folder: its folders are created, breadcrumbs work', async () => {
    const dir = tempTree('folder', { 'intro.md': 'Welcome to the handbook.', 'chapters/one.md': 'Chapter one: water quality.' });
    await (await page.$('[data-testid="knowledge-folder-input"]')).uploadFile(dir);
    await expectFiles(s, ['folder', 'guide.md', 'roast.txt', 'dropped.md']);
    await openFolder(s, 'folder');
    await expectFiles(s, ['chapters', 'intro.md']);
    await openFolder(s, 'chapters');
    await expectFiles(s, ['one.md']);
    const crumbs = await page.$eval('[data-testid="knowledge-crumbs"]', (e) => e.innerText.replace(/\s+/g, ' '));
    if (!/All files \/ folder \/ chapters/.test(crumbs)) throw new Error(`crumbs: ${crumbs}`);
    if (!/\?dir=/.test(page.url())) throw new Error('folder not in the URL');
    // A reload keeps the folder (deep link).
    await s.navigating(() => page.reload({ waitUntil: 'domcontentloaded' }));
    await page.waitForSelector('[data-testid="knowledge-file"]', { visible: true });
    await expectFiles(s, ['one.md']);
    await axe(s, 'folder');
    await shots(s, SHOTS, 'folder', { prepare: () => page.waitForSelector('[data-testid="knowledge-file"]', { visible: true }) });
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
    if (!/\/api\/v1\/files\/[0-9a-f-]+\/content\?attachment=true/.test(href)) throw new Error(`download link ${href}`);
    await axe(s, 'viewer');
    await shots(s, SHOTS, 'viewer', {
      prepare: async () => {
        if (!(await page.$('[data-testid="knowledge-file-text"]'))) {
          await page.waitForSelector('[data-testid="knowledge-file"]', { visible: true });
          await rowAction(s, 'knowledge-file', 'guide.md', 'knowledge-file-view');
          await page.waitForSelector('[data-testid="knowledge-file-text"]', { visible: true });
        }
        await sleep(250);
      },
    });
    if (!(await page.$('[data-testid="knowledge-file-viewer"]'))) {
      await page.waitForSelector('[data-testid="knowledge-file"]', { visible: true });
      await rowAction(s, 'knowledge-file', 'guide.md', 'knowledge-file-view');
      await dialogOpen(s, 'knowledge-file-viewer');
    }
    await page.keyboard.press('Escape');
    await dialogClosed(s, 'knowledge-file-viewer');
  });

  await s.step('folders: create, rename, move a file in, delete keeping files', async () => {
    await page.click('[data-testid="knowledge-add-menu"]');
    await page.waitForSelector('[data-testid="knowledge-new-folder"]', { visible: true });
    await page.click('[data-testid="knowledge-new-folder"]');
    await dialogOpen(s, 'knowledge-name-dialog');
    await page.type('#knowledge-name-input', 'Archive');
    await page.keyboard.press('Enter');
    await dialogClosed(s, 'knowledge-name-dialog');
    await expectFiles(s, ['Archive', 'folder', 'guide.md', 'roast.txt', 'dropped.md']);

    // A second folder with the same name is refused with our message.
    s.expectHttp(400, /\/dirs\/create$/, 'POST');
    await page.click('[data-testid="knowledge-add-menu"]');
    await page.waitForSelector('[data-testid="knowledge-new-folder"]', { visible: true });
    await page.click('[data-testid="knowledge-new-folder"]');
    await dialogOpen(s, 'knowledge-name-dialog');
    await page.type('#knowledge-name-input', 'folder');
    await page.click('[data-testid="knowledge-name-save"]');
    await waitFor(async () => /already here/.test(await dialogText(s, 'knowledge-name-dialog')), { what: 'name taken' });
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
    await waitFor(async () => (await page.$$('[data-testid="knowledge-move-dir"]')).length === 2, { what: 'two folders to pick' });
    const disabledHere = await page.$eval('[data-testid="knowledge-move-here"]', (e) => e.disabled);
    if (!disabledHere) throw new Error('moving to the same folder is offered');
    for (const h of await page.$$('[data-testid="knowledge-move-dir"]')) {
      if ((await h.evaluate((e) => e.innerText)).includes('Old notes')) await h.click();
    }
    await waitFor(async () => /Move to Old notes/.test(await dialogText(s, 'knowledge-move-dialog')), { what: 'in Old notes' });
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

  await s.step('delete a folder with its files', async () => {
    await rowAction(s, 'knowledge-dir', 'folder', 'knowledge-dir-delete');
    await dialogOpen(s, 'knowledge-delete-folder-dialog');
    await page.click('[data-testid="knowledge-delete-folder-all"]');
    await dialogClosed(s, 'knowledge-delete-folder-dialog');
    await expectFiles(s, ['guide.md', 'roast.txt', 'dropped.md']);
    const all = await api(BASE, admin, 'GET', `/api/v1/knowledge/${kbId}/files`);
    if (all.items.some((f) => ['intro.md', 'one.md'].includes(f.filename))) throw new Error('folder files still linked');
  });

  await s.step('search files by their text', async () => {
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

  await s.step('remove a file', async () => {
    await rowAction(s, 'knowledge-file', 'dropped.md', 'knowledge-file-remove');
    await page.waitForSelector('[data-testid="confirm-dialog-confirm"]', { visible: true });
    await page.click('[data-testid="confirm-dialog-confirm"]');
    await expectToast(s, /Removed “dropped.md”/);
    await expectFiles(s, ['guide.md', 'roast.txt']);
    await axe(s, 'files');
    await shots(s, SHOTS, 'detail', { prepare: () => page.waitForSelector('[data-testid="knowledge-file"]', { visible: true }) });
    await noSidewaysScroll(s, 'detail');
  });

  await s.step('access: everyone can read, a person can edit, a group can read', async () => {
    await page.click('[data-testid="knowledge-access"]');
    await dialogOpen(s, 'knowledge-access-dialog');
    await waitFor(async () => /Not shared with anyone yet/.test(await dialogText(s, 'knowledge-access-dialog')), { what: 'empty access' });
    await page.click('[data-testid="knowledge-access-public"]');
    await page.type('#knowledge-access-search', 'Kim');
    await waitFor(async () => (await dialogText(s, 'knowledge-access-dialog')).includes('kn-kim@atrium.test'), { what: 'Kim found' });
    await page.click('[data-testid="knowledge-access-candidate"]');
    await page.type('#knowledge-access-search', 'Kn Wri');
    await waitFor(async () => /Kn Writers/.test(await page.$eval('.knowledge-results', (e) => e.innerText).catch(() => '')), { what: 'group found' });
    await page.click('[data-testid="knowledge-access-candidate"]');
    await waitFor(async () => (await page.$$('[data-testid="knowledge-grantee"]')).length === 2, { what: 'two grantees' });
    // Kim can edit.
    await page.$$eval('[data-testid="knowledge-grantee"]', (rows) => {
      const row = rows.find((r) => r.innerText.includes('Kim Writer'));
      const sel = row.querySelector('select');
      const setter = Object.getOwnPropertyDescriptor(HTMLSelectElement.prototype, 'value').set;
      setter.call(sel, 'Write');
      sel.dispatchEvent(new Event('change', { bubbles: true }));
    });
    await axe(s, 'access dialog');
    await page.screenshot({ path: path.join(SHOTS, 'access-1440.png') });
    await page.click('[data-testid="knowledge-access-save"]');
    await dialogClosed(s, 'knowledge-access-dialog');
    await expectToast(s, /Access updated/);
    await expectText(s, /Everyone/);
    const kb = await api(BASE, admin, 'GET', `/api/v1/knowledge/${kbId}`);
    const got = kb.access_grants.map((g) => `${g.principal_type}:${g.principal_id}:${g.permission}`).sort();
    const want = ['user:*:read', `user:${kimId}:read`, `user:${kimId}:write`, `group:${groupId}:read`].sort();
    if (got.join() !== want.join()) throw new Error(`grants ${got.join()} != ${want.join()}`);
    // Reopened, it shows the saved state with names.
    await page.click('[data-testid="knowledge-access"]');
    await dialogOpen(s, 'knowledge-access-dialog');
    await waitFor(async () => {
      const t = await dialogText(s, 'knowledge-access-dialog');
      return t.includes('Kim Writer') && t.includes('Kn Writers');
    }, { what: 'names loaded' });
    const level = await page.$$eval('[data-testid="knowledge-grantee"] select', (els) => els.map((e) => e.value).sort().join());
    if (level !== 'Read,Write') throw new Error(`levels ${level}`);
    const shotAccess = async () => {
      if (!(await page.$('[data-testid="knowledge-access-dialog"]'))) {
        await page.waitForSelector('[data-testid="knowledge-access"]', { visible: true });
        await page.click('[data-testid="knowledge-access"]');
        await dialogOpen(s, 'knowledge-access-dialog');
      }
      await waitFor(async () => (await dialogText(s, 'knowledge-access-dialog')).includes('Kn Writers'), { what: 'names' });
      await sleep(250);
    };
    await page.setViewport({ width: 390, height: 844 });
    await shotAccess();
    await page.screenshot({ path: path.join(SHOTS, 'access-390.png') });
    await page.setViewport({ width: 1440, height: 900 });
    await page.keyboard.press('Escape');
    await dialogClosed(s, 'knowledge-access-dialog');
  });

  await s.step('edit details', async () => {
    await page.click('[data-testid="knowledge-menu"]');
    await page.waitForSelector('[data-testid="knowledge-edit"]', { visible: true });
    await page.click('[data-testid="knowledge-edit"]');
    await dialogOpen(s, 'knowledge-form-dialog');
    const current = await page.$eval('#knowledge-name', (e) => e.value);
    if (current !== 'Coffee guide') throw new Error(`name field ${current}`);
    await page.$eval('#knowledge-name', (e) => e.select());
    await page.type('#knowledge-name', 'Coffee handbook');
    await page.click('[data-testid="knowledge-form-save"]');
    await dialogClosed(s, 'knowledge-form-dialog');
    await waitFor(async () => (await page.$eval('[data-testid="knowledge-name"]', (e) => e.innerText)) === 'Coffee handbook', { what: 'renamed' });
    // Still editable after the update (the update response says write_access: false).
    await page.waitForSelector('[data-testid="knowledge-add-files"]', { visible: true });
    const kb = await api(BASE, admin, 'GET', `/api/v1/knowledge/${kbId}`);
    if (kb.name !== 'Coffee handbook' || kb.access_grants.length !== 4) throw new Error(`after edit: ${kb.name}, ${kb.access_grants.length} grants`);
  });

  await s.step('sync with a folder: first sync, then changes', async () => {
    syncKbId = (await api(BASE, admin, 'POST', '/api/v1/knowledge/create', { name: 'Synced docs', description: 'Mirrors a folder' })).id;
    const dir = tempTree('project-docs', { 'readme.md': 'Read me first.', 'notes/setup.md': 'Install the tools.', '.hidden': 'skip me' });
    await s.goto(`/workspace/knowledge/${syncKbId}`, { waitFor: '[data-testid="knowledge-files"]' });
    await s.idle();
    await page.click('[data-testid="knowledge-menu"]');
    await page.waitForSelector('[data-testid="knowledge-sync"]', { visible: true });
    const [chooser] = await Promise.all([page.waitForFileChooser(), page.click('[data-testid="knowledge-sync"]')]);
    await chooser.accept([dir]);
    await dialogOpen(s, 'knowledge-sync-dialog');
    await waitFor(async () => /2 new/.test(await dialogText(s, 'knowledge-sync-dialog')), { what: 'first diff' });
    await axe(s, 'sync review');
    await page.click('[data-testid="knowledge-sync-apply"]');
    await waitFor(async () => /2 added, 0 updated, 0 removed/.test(await dialogText(s, 'knowledge-sync-dialog')), { what: 'first sync done', timeout: 30000 });
    await page.click('[data-testid="knowledge-sync-close"]');
    await dialogClosed(s, 'knowledge-sync-dialog');
    await expectFiles(s, ['notes', 'readme.md']);

    // Change one file, remove one, add one: the next sync sends only those.
    fs.writeFileSync(path.join(dir, 'readme.md'), 'Read me first. Updated.');
    fs.rmSync(path.join(dir, 'notes'), { recursive: true });
    fs.writeFileSync(path.join(dir, 'changelog.md'), 'Version 2.');
    await page.click('[data-testid="knowledge-menu"]');
    await page.waitForSelector('[data-testid="knowledge-sync"]', { visible: true });
    const [chooser2] = await Promise.all([page.waitForFileChooser(), page.click('[data-testid="knowledge-sync"]')]);
    await chooser2.accept([dir]);
    await dialogOpen(s, 'knowledge-sync-dialog');
    await waitFor(async () => /1 new, 1 changed, 1 removed/.test(await dialogText(s, 'knowledge-sync-dialog')), { what: 'second diff' });
    await page.screenshot({ path: path.join(SHOTS, 'sync-review-1440.png') });
    await page.click('[data-testid="knowledge-sync-apply"]');
    await waitFor(async () => /1 added, 1 updated, 1 removed/.test(await dialogText(s, 'knowledge-sync-dialog')), { what: 'second sync done', timeout: 30000 });
    await page.click('[data-testid="knowledge-sync-close"]');
    await dialogClosed(s, 'knowledge-sync-dialog');
    await expectFiles(s, ['changelog.md', 'readme.md']);
    const files = await api(BASE, admin, 'GET', `/api/v1/knowledge/${syncKbId}/files`);
    if (files.total !== 2) throw new Error(`synced base has ${files.total} files`);
    const readme = files.items.find((f) => f.filename === 'readme.md');
    const text = await api(BASE, admin, 'GET', `/api/v1/files/${readme.id}/data/content`);
    if (!/Updated/.test(text.content)) throw new Error('readme not updated');
    // A third sync has nothing to do.
    await page.click('[data-testid="knowledge-menu"]');
    await page.waitForSelector('[data-testid="knowledge-sync"]', { visible: true });
    const [chooser3] = await Promise.all([page.waitForFileChooser(), page.click('[data-testid="knowledge-sync"]')]);
    await chooser3.accept([dir]);
    await dialogOpen(s, 'knowledge-sync-dialog');
    await waitFor(async () => /Already in sync/.test(await dialogText(s, 'knowledge-sync-dialog')), { what: 'no-op sync' });
    await page.click('[data-testid="knowledge-sync-close"]');
    await dialogClosed(s, 'knowledge-sync-dialog');
  });

  await s.step('list: search, filters, sort, cards', async () => {
    await s.goto('/workspace/knowledge', { waitFor: '[data-testid="knowledge-card"]' });
    await s.idle();
    await expectText(s, /Coffee handbook/);
    await expectText(s, /Synced docs/);
    const card = await page.$$eval('[data-testid="knowledge-card"]', (els) => els.find((e) => e.innerText.includes('Coffee handbook'))?.innerText || '');
    if (!/2 files/.test(card) || !/Everyone/.test(card)) throw new Error(`card: ${card}`);
    await page.type('#knowledge-search', 'brewing');
    await waitFor(async () => {
      const names = await page.$$eval('[data-testid="knowledge-card"] .knowledge-card-title', (els) => els.map((e) => e.innerText));
      return names.length === 1 && names[0] === 'Coffee handbook';
    }, { what: 'search by description' });
    await page.$eval('#knowledge-search', (e) => e.select());
    await page.type('#knowledge-search', 'zzz-no-such-base');
    await expectText(s, /No knowledge base matches “zzz-no-such-base”/);
    await page.$eval('#knowledge-search', (e) => e.select());
    await page.keyboard.press('Backspace');
    await page.waitForSelector('[data-testid="knowledge-card"]', { visible: true });
    // Sort by name: "Coffee handbook" comes before "Synced docs".
    const selects = await page.$$('.knowledge-tools select');
    await selects[1].select('name');
    await waitFor(async () => {
      const names = await page.$$eval('[data-testid="knowledge-card"] .knowledge-card-title', (els) => els.map((e) => e.innerText));
      const a = names.indexOf('Coffee handbook');
      const b = names.indexOf('Synced docs');
      return a >= 0 && b > a;
    }, { what: 'sorted by name' });
    await selects[0].select('shared');
    await waitFor(async () => !(await mainText(s)).includes('Coffee handbook'), { what: 'shared with me hides own' });
    await selects[0].select('mine');
    await expectText(s, /Coffee handbook/);
    await selects[0].select('all');
    await s.idle();
    await axe(s, 'list');
    await shots(s, SHOTS, 'list', { prepare: () => page.waitForSelector('[data-testid="knowledge-card"]', { visible: true }) });
    await noSidewaysScroll(s, 'list');
  });

  await s.step('chat with it: the composer gets the knowledge base', async () => {
    await s.goto(kbUrl(), { waitFor: '[data-testid="knowledge-chat"]' });
    await s.idle();
    await s.navigating(async () => {
      await page.click('[data-testid="knowledge-chat"]');
      await waitPath(s, /^\/$/);
    });
    await page.waitForSelector('[data-testid="composer-knowledge"]', { visible: true });
    const chip = await page.$eval('[data-testid="composer-knowledge"]', (e) => e.innerText);
    if (!chip.includes('Coffee handbook')) throw new Error(`chip: ${chip}`);
    await s.idle();
    await page.screenshot({ path: path.join(SHOTS, 'chat-handoff-1440.png') });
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

  await s.step('delete a knowledge base', async () => {
    await s.goto(`/workspace/knowledge/${syncKbId}`, { waitFor: '[data-testid="knowledge-menu"]' });
    await s.idle();
    await page.click('[data-testid="knowledge-menu"]');
    await page.waitForSelector('[data-testid="knowledge-delete"]', { visible: true });
    await page.click('[data-testid="knowledge-delete"]');
    await page.waitForSelector('[data-testid="confirm-dialog-confirm"]', { visible: true });
    await sleep(250);
    await axe(s, 'delete confirm');
    await s.navigating(async () => {
      await page.click('[data-testid="confirm-dialog-confirm"]');
      await waitPath(s, /^\/workspace\/knowledge$/);
    });
    await expectToast(s, /Deleted “Synced docs”/);
    await expectNoText(s, /Synced docs/);
    s.expectHttp(404, new RegExp(`/api/v1/knowledge/${syncKbId}$`), 'GET');
    const r = await fetch(`${BASE}/api/v1/knowledge/${syncKbId}`, { headers: { Authorization: `Bearer ${admin}` } });
    if (r.status !== 404) throw new Error(`deleted base answers ${r.status}`);
    // Its page now says so.
    await s.goto(`/workspace/knowledge/${syncKbId}`, { waitFor: '.ui-empty' });
    await expectText(s, /This knowledge base doesn't exist/);
    await axe(s, 'missing');
    await shots(s, SHOTS, 'missing', { prepare: () => page.waitForSelector('.ui-empty', { visible: true }) });
  });

  await finish(s);
} catch (err) {
  await finish(s, err);
}
