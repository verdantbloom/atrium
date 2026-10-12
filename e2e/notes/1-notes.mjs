// Notes e2e: the list (empty, pinned, recent, search, mine/shared filter, rename, pin, delete), the editor (create,
// title, typing with CodeMirror, save state, persisted text, preview, delete), errors (missing note), and attaching a
// note to a chat (from the note and from the composer's picker) against the real backend and the mock model.
//
//   node e2e/notes/1-notes.mjs http://127.0.0.1:21310
// Screenshots go to $ATRIUM_SHOTS (default reports/atrium-notes).
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { api, apiToken, axe, finish, launch, noSidewaysScroll, pathOf, shots, signIn, sleep, waitFor, waitPath } from '../lib.mjs';
import { clickMenuItem, editorText, noteIdFromPath, openAttachPicker, openNote, typeInEditor, waitSaved, waitText } from './support/helpers.mjs';

const HERE = path.dirname(fileURLToPath(import.meta.url));
const SHOTS = process.env.ATRIUM_SHOTS || path.resolve(HERE, '../../../reports/atrium-notes');
const base = process.argv[2];
const s = await launch(base, { tag: 'notes', out: SHOTS });
const { page } = s;
// Suites share one database per run: every title carries a run stamp, and counts are measured, not assumed.
const stamp = Date.now().toString(36).slice(-5);
const T = (name) => `${name} ${stamp}`;
let token;
let noteId;

const rowTitles = (section) =>
  page.$$eval(`[data-testid="${section}"] [data-testid="notes-row"] .notes-row-title`, (els) => els.map((e) => e.textContent.trim()));

try {
  await s.step('sign in and open notes from the sidebar', async () => {
    token = await apiToken(base);
    await signIn(s);
    await page.click('a[href="/notes"]');
    await waitPath(s, /^\/notes$/);
    await page.waitForSelector('[data-testid="notes-page"]', { visible: true });
    await waitFor(() => page.$('[data-testid="notes-row"], .ui-empty'), { what: 'list or empty state' });
  });

  await s.step('empty list explains notes', async () => {
    const mine = await api(base, token, 'GET', '/api/v1/notes/');
    if (mine.length === 0) {
      await page.waitForSelector('[data-testid="notes-empty-new"]', { visible: true });
      await shots(s, SHOTS, 'list-empty', {
        prepare: async () => {
          await page.waitForSelector('[data-testid="notes-empty-new"]', { visible: true });
        },
      });
      await axe(s, 'list-empty');
    }
  });

  await s.step('new note opens the editor with the title selected', async () => {
    await page.goto(`${base}/notes`, { waitUntil: 'domcontentloaded' });
    await page.waitForSelector('[data-testid="notes-new"]', { visible: true });
    await page.click('[data-testid="notes-new"]');
    await waitPath(s, /^\/notes\/[0-9a-f-]{36}$/);
    noteId = noteIdFromPath(pathOf(s));
    await page.waitForSelector('[data-testid="notes-editor-content"]', { visible: true });
    await waitFor(() => page.$eval('[data-testid="notes-save-state"]', (e) => e.dataset.state === 'saved'), { what: 'joined' });
    const selected = await page.evaluate(() => {
      const el = document.activeElement;
      return el?.dataset?.testid === 'notes-title' && el.selectionEnd - el.selectionStart === el.value.length;
    });
    if (!selected) throw new Error('the title of a new note should be focused and selected');
  });

  await s.step('title and text are saved', async () => {
    await page.keyboard.type(T('Groceries'));
    await page.keyboard.press('Enter');
    await typeInEditor(page, '# Shopping\n- banana\n- apples', { focus: false });
    await waitSaved(page);
    const note = await waitFor(
      async () => {
        const n = await api(base, token, 'GET', `/api/v1/notes/${noteId}`);
        return n.title === T('Groceries') && n.data?.content?.md === '# Shopping\n- banana\n- apples' ? n : null;
      },
      { what: 'note saved on the server' },
    );
    if (note.write_access !== true) throw new Error('owner should have write access');
  });

  await s.step('the text survives a reload', async () => {
    await s.navigating(() => page.reload({ waitUntil: 'domcontentloaded' }));
    await page.waitForSelector('[data-testid="notes-editor-content"]', { visible: true });
    await waitFor(async () => (await editorText(page)).includes('- apples'), { what: 'text after reload' });
    const title = await page.$eval('[data-testid="notes-title"]', (e) => e.value);
    if (title !== T('Groceries')) throw new Error(`title after reload: ${title}`);
  });

  await s.step('an edit made outside the editor shows up live', async () => {
    // e.g. a tool rewriting the note from a chat: the server announces it with events:note.
    await sleep(3000);
    const md = '# Shopping\n- banana\n- apples\n- pears';
    await api(base, token, 'POST', `/api/v1/notes/${noteId}/update`, { title: T('Groceries'), data: { content: { md } } });
    await waitText(page, md, 'outside edit in the editor');
    await waitSaved(page);
    await typeInEditor(page, '');
    for (let i = 0; i < '\n- pears'.length; i++) await page.keyboard.press('Backspace');
    await waitText(page, '# Shopping\n- banana\n- apples', 'local edit after the outside edit');
    await waitSaved(page);
    await waitFor(async () => (await api(base, token, 'GET', `/api/v1/notes/${noteId}`)).data?.content?.md === '# Shopping\n- banana\n- apples', {
      what: 'saved after the outside edit',
    });
  });

  await s.step('preview renders the markdown', async () => {
    await page.click('[data-testid="notes-preview-toggle"]');
    await page.waitForSelector('[data-testid="notes-preview"] h1', { visible: true });
    const h1 = await page.$eval('[data-testid="notes-preview"] h1', (e) => e.textContent);
    if (h1 !== 'Shopping') throw new Error(`preview heading: ${h1}`);
    const items = await page.$$eval('[data-testid="notes-preview"] li', (els) => els.map((e) => e.textContent));
    if (items.join(',') !== 'banana,apples') throw new Error(`preview list: ${items}`);
    await shots(s, SHOTS, 'preview', {
      prepare: async () => {
        await page.waitForSelector('[data-testid="notes-editor-page"]', { visible: true });
        if (!(await page.$('[data-testid="notes-preview"]'))) {
          await page.waitForSelector('[data-testid="notes-preview-toggle"]', { visible: true });
          await page.click('[data-testid="notes-preview-toggle"]');
        }
        await page.waitForSelector('[data-testid="notes-preview"] h1', { visible: true });
      },
    });
    await axe(s, 'preview');
    await page.waitForSelector('[data-testid="notes-preview-toggle"]', { visible: true });
    if (await page.$('[data-testid="notes-preview"]')) await page.click('[data-testid="notes-preview-toggle"]');
    await page.waitForSelector('[data-testid="notes-editor-content"]', { visible: true });
  });

  await s.step('editor screens: shots, axe, no sideways scroll', async () => {
    await typeInEditor(page, '\n\nSome **bold** text, a [link](https://example.com) and `code`.\n> a quote');
    await waitSaved(page);
    const full = '# Shopping\n- banana\n- apples\n\nSome **bold** text, a [link](https://example.com) and `code`.\n> a quote';
    await waitFor(async () => (await api(base, token, 'GET', `/api/v1/notes/${noteId}`)).data?.content?.md === full, { what: 'full text saved' });
    if ((await editorText(page)) !== full) throw new Error(`editor text: ${JSON.stringify(await editorText(page))}`);
    await shots(s, SHOTS, 'editor', {
      prepare: async () => {
        await page.waitForSelector('[data-testid="notes-editor-content"]', { visible: true });
        await waitFor(async () => (await editorText(page)).includes('a quote'), { what: 'editor text' });
        await page.evaluate(() => document.activeElement?.blur());
      },
    });
    await axe(s, 'editor');
    await noSidewaysScroll(s, 'editor');
  });

  await s.step('list: pinned, recent and search', async () => {
    const other = await api(base, token, 'POST', '/api/v1/notes/create', {
      title: T('Ideas'),
      data: { content: { md: 'A todo list for later: write the release notes.' } },
    });
    await api(base, token, 'POST', '/api/v1/notes/create', {
      title: T('A note with a very long title that has to wrap or truncate on small phone screens'),
      data: { content: { md: 'Long words: ' + 'supercalifragilistic'.repeat(8) } },
    });
    await s.goto('/notes', { waitFor: '[data-testid="notes-recent"]' });
    await waitFor(async () => (await rowTitles('notes-recent')).includes(T('Ideas')), { what: 'Ideas in recent' });
    // Pin from the row menu: it moves to Pinned.
    const row = await page.$(`[data-testid="notes-row"][data-note-id="${other.id}"]`);
    await (await row.$('[data-testid="notes-row-menu"]')).click();
    await clickMenuItem(page, 'notes-row-pin-toggle');
    await waitFor(async () => (await rowTitles('notes-pinned')).includes(T('Ideas')), { what: 'Ideas pinned' });
    if ((await rowTitles('notes-recent')).includes(T('Ideas'))) throw new Error('a pinned note should not repeat under recent');
    const pinned = await api(base, token, 'GET', '/api/v1/notes/pinned');
    if (!pinned.some((n) => n.id === other.id)) throw new Error('pin not saved');
    await shots(s, SHOTS, 'list', {
      prepare: async () => {
        await page.waitForSelector('[data-testid="notes-pinned"]', { visible: true });
      },
    });
    await axe(s, 'list');
    await noSidewaysScroll(s, 'list');
    // Search matches text, not just titles.
    await page.type('#notes-search', `banana`);
    await waitFor(async () => {
      const t = await rowTitles('notes-results');
      return t.length >= 1 && t.includes(T('Groceries')) && !t.includes(T('Ideas'));
    }, { what: 'search results' });
    await shots(s, SHOTS, 'list-search', {
      prepare: async () => {
        await page.waitForSelector('#notes-search', { visible: true });
        if ((await page.$eval('#notes-search', (e) => e.value)) !== 'banana') await page.type('#notes-search', 'banana');
        await page.waitForSelector('[data-testid="notes-results"]', { visible: true });
      },
    });
    await page.$eval('#notes-search', (e) => e.select());
    await page.keyboard.type(`zzzz-${stamp}`);
    await page.waitForSelector('.ui-empty', { visible: true });
    await page.$eval('#notes-search', (e) => e.select());
    await page.keyboard.press('Backspace');
    // "Shared with me" is empty for the admin; "Mine" lists the admin's notes.
    await page.click('[data-testid="notes-scope-shared"]');
    await page.waitForSelector('.ui-empty', { visible: true });
    await page.click('[data-testid="notes-scope-mine"]');
    await waitFor(async () => (await rowTitles('notes-results')).includes(T('Ideas')), { what: 'mine' });
    await page.click('[data-testid="notes-scope-all"]');
    await page.waitForSelector('[data-testid="notes-pinned"]', { visible: true });
  });

  await s.step('rename and unpin from the list', async () => {
    const row = await page.waitForSelector(`[data-testid="notes-pinned"] [data-testid="notes-row"]:has(.notes-row-title)`);
    const id = await row.evaluate((e) => e.dataset.noteId);
    await (await row.$('[data-testid="notes-row-menu"]')).click();
    await clickMenuItem(page, 'notes-row-rename');
    await page.waitForSelector('#notes-rename-input', { visible: true });
    await page.$eval('#notes-rename-input', (e) => e.select());
    await page.keyboard.type(T('Ideas renamed'));
    await page.click('[data-testid="notes-rename-save"]');
    await waitFor(async () => (await rowTitles('notes-pinned')).includes(T('Ideas renamed')), { what: 'renamed row' });
    const n = await api(base, token, 'GET', `/api/v1/notes/${id}`);
    if (n.title !== T('Ideas renamed')) throw new Error(`rename not saved: ${n.title}`);
    const again = await page.$(`[data-testid="notes-pinned"] [data-testid="notes-row"][data-note-id="${id}"]`);
    await (await again.$('[data-testid="notes-row-menu"]')).click();
    await clickMenuItem(page, 'notes-row-pin-toggle');
    await waitFor(async () => !(await page.$(`[data-testid="notes-pinned"] [data-note-id="${id}"]`)), { what: 'unpinned' });
  });

  await s.step('delete from the list', async () => {
    const target = await api(base, token, 'POST', '/api/v1/notes/create', { title: T('Scratch') });
    await s.goto('/notes', { waitFor: `[data-note-id="${target.id}"]` });
    const row = await page.$(`[data-testid="notes-row"][data-note-id="${target.id}"]`);
    await (await row.$('[data-testid="notes-row-menu"]')).click();
    await clickMenuItem(page, 'notes-row-delete');
    await page.waitForSelector('.ui-modal [role="dialog"], [role="dialog"]', { visible: true });
    await sleep(250);
    await axe(s, 'delete-confirm');
    await page.click('[data-testid="confirm-dialog-confirm"]');
    await waitFor(async () => !(await page.$(`[data-note-id="${target.id}"]`)), { what: 'row removed' });
    const all = await api(base, token, 'GET', '/api/v1/notes/');
    if (all.some((n) => n.id === target.id)) throw new Error('note not deleted on the server');
  });

  await s.step('a missing note shows a clear message', async () => {
    s.expectHttp(404, /^\/api\/v1\/notes\/00000000-0000-0000-0000-00000000dead$/, 'GET');
    await s.goto('/notes/00000000-0000-0000-0000-00000000dead', { waitFor: '[data-testid="notes-editor-error"]' });
    const msg = await page.$eval('[data-testid="notes-editor-error"]', (e) => e.innerText);
    if (!/doesn't exist/.test(msg)) throw new Error(`unexpected message: ${msg}`);
    if (pathOf(s) !== '/notes/00000000-0000-0000-0000-00000000dead') throw new Error('should stay on the page (not sign out)');
  });

  await s.step('use a note in a chat: it is attached and sent as context', async () => {
    await openNote(s, noteId);
    await page.click('[data-testid="notes-use-in-chat"]');
    await waitPath(s, /^\/$/);
    await page.waitForSelector('[data-testid="composer-file"]', { visible: true });
    const chip = await page.$eval('[data-testid="composer-file"]', (e) => e.innerText);
    if (!chip.includes(T('Groceries'))) throw new Error(`attachment chip: ${chip}`);
    // Changing the viewport reloads the page: attach again through the composer's picker when the chip is gone.
    const reattach = async () => {
      await page.waitForSelector('[data-testid="notes-attach-btn"]', { visible: true });
      await s.idle();
      if (!(await page.$('[data-testid="composer-file"]'))) {
        await openAttachPicker(page);
        await page.type('#notes-attach-search', T('Groceries'));
        await waitFor(async () => (await page.$$('[data-testid="notes-attach-item"]')).length === 1, { what: 'one match' });
        await page.click('[data-testid="notes-attach-item"]');
      }
      await page.waitForSelector('[data-testid="composer-file"]', { visible: true });
    };
    await shots(s, SHOTS, 'chat-attached', { prepare: reattach });
    await reattach();
    await page.waitForSelector('textarea', { visible: true });
    await page.type('textarea', 'What is on my shopping list?');
    await page.keyboard.press('Enter');
    await waitPath(s, /^\/c\/[0-9a-f-]{36}$/, 30000);
    const chatId = pathOf(s).split('/')[2];
    const chat = await waitFor(
      async () => {
        const c = await api(base, token, 'GET', `/api/v1/chats/${chatId}`);
        const msgs = Object.values(c.chat?.history?.messages || {});
        const user = msgs.find((m) => m.role === 'user');
        const done = msgs.some((m) => m.role === 'assistant' && m.done !== false && (m.content || '').length > 0);
        return user && done ? { user } : null;
      },
      { timeout: 30000, what: 'chat with a reply' },
    );
    const files = chat.user.files || [];
    if (!files.some((f) => f.type === 'note' && f.id === noteId)) throw new Error(`note not in the message files: ${JSON.stringify(files)}`);
  });

  await s.step('attach a note from the composer picker', async () => {
    await s.goto('/', { waitFor: '[data-testid="notes-attach-btn"]' });
    await s.idle();
    await openAttachPicker(page);
    await page.type('#notes-attach-search', 'banana');
    await waitFor(
      async () => {
        const names = await page.$$eval('[data-testid="notes-attach-item"]', (els) => els.map((e) => e.innerText));
        return names.length > 0 && names.every((n) => n.includes('Groceries'));
      },
      { what: 'picker search' },
    );
    await sleep(200);
    await axe(s, 'attach-picker');
    await page.click('[data-testid="notes-attach-item"]');
    await page.waitForSelector('[data-testid="composer-file"]', { visible: true });
    await page.click('[data-testid="composer-file-remove"]');
    await waitFor(async () => !(await page.$('[data-testid="composer-file"]')), { what: 'attachment removed' });
  });

  await s.step('delete from the editor', async () => {
    const target = await api(base, token, 'POST', '/api/v1/notes/create', { title: T('Delete me'), data: { content: { md: 'bye' } } });
    await openNote(s, target.id);
    await page.click('[data-testid="notes-more-menu"]');
    await clickMenuItem(page, 'notes-delete');
    await page.waitForSelector('[data-testid="confirm-dialog-confirm"]', { visible: true });
    await page.click('[data-testid="confirm-dialog-confirm"]');
    await waitPath(s, /^\/notes$/);
    await waitFor(async () => !(await page.$(`[data-note-id="${target.id}"]`)), { what: 'gone from the list' });
  });
} catch (err) {
  await finish(s, err);
}
await finish(s);
