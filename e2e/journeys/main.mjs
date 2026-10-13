// Main journey: one continuous path through the real UI, from an admin setting up a new person to that person
// sharing a chat that a signed-out reader then opens.
//
//  1. Admin signs in, adds a user (name, email, password, role User) in Admin → Users.
//  2. Admin makes what the user needs available: shares the `mock` model with everyone (Admin → Models) and allows
//     sharing chats by open link in the default permissions (Admin → Groups → Default permissions). Signs out.
//  3. The new user signs in through /auth.
//  4. Chat: the reply streams (the word count grows over several samples); a second question is stopped mid-reply
//     (the partial stays frozen and the server stores exactly what is shown); regenerate (a second version, 2/2);
//     edit the first question (a new branch, 2/2, with one question); switch branches and versions with the
//     controls and check the texts; reload the deep link /c/<id>: the same branch and version come back.
//  5. Attach a .txt with a distinctive fact through the composer's attach button, ask about it: the reply shows the
//     file as a source (chip + sources panel with the passage); a reload keeps it.
//  6. Sidebar: rename the chat, create a project and move the chat into it, pin it; a reload keeps title, pin and
//     project (UI and server); unpinned, it shows inside its project (also after a reload); pinned again.
//  7. Share dialog: create a link, open it to anyone, copy it (clipboard = the link).
//  8. Sign out, open the link: the shared conversation renders (questions, answers, the source), without the shell.
// Key screens: shots (1440, 768, 390) named main-<screen>, axe and noSidewaysScroll.
import { launch, signIn, signOut, finish, shots, axe, noSidewaysScroll, apiToken, api, waitFor, waitPath, sleep, SIZES_3, ADMIN } from '../lib.mjs';
import { sel, send, texts, replyText, wordCount, waitWords, aiState, waitReply, chatIdOf, action, siblingPos } from '../chat-thread/lib/thread.mjs';
import {
  SHOTS, TAG, expectText, expectToast, dialog, gone, fill, factFile, storedChat, storedBranch, norm, rowSel, folderSel, sectionTitles,
  openDrawer, openChatMenu, choose,
} from './lib/main.mjs';

const base = process.argv[2];
const s = await launch(base, { tag: 'journey:main', out: SHOTS });
const { page } = s;

const USER = { name: `Nora Quill ${TAG}`, email: `nora-${TAG}@atrium.test`, password: `nora-pass-${TAG}` };
const Q1 = 'What makes a lighthouse visible at night?';
const Q2 = 'Tell me a long story about the harbour';
const Q1_EDITED = 'What makes a lighthouse visible in thick fog?';
const FACT = `The keeper's cat at Gull Point lighthouse is called Biscuit Thunder ${TAG}.`;
const FILE = `gull-point-${TAG}.txt`;
const TITLE = `Lighthouse notes ${TAG}`;
const PROJECT = `Coast ${TAG}`;

const tid = (id) => `[data-testid="${id}"]`;
/** Titles of the chats listed inside the project (opened if it is closed). */
const inProject = async () => {
  const head = `${folderSel(PROJECT)} > .sidebar-folder-head [data-testid="sidebar-folder-toggle"]`;
  if (await page.$(`${folderSel(PROJECT)}[data-open="false"]`)) await page.click(head);
  return page.$$eval(`${folderSel(PROJECT)} [data-testid="sidebar-chat"]`, (els) => els.map((e) => e.querySelector('.sidebar-chat-title').textContent)).catch(() => []);
};
const key = async (name, opts = {}) => {
  await shots(s, SHOTS, `main-${name}`, { sizes: SIZES_3, ...opts });
};

let adminToken;
let userToken;
let userId;
let chatId;
let shareLink;

try {
  adminToken = await apiToken(base);

  // ---- 1-2. the admin --------------------------------------------------------------------------------------------

  await s.step('admin signs in', () => signIn(s, ADMIN));

  await s.step('admin adds a user in Admin → Users', async () => {
    const open = async () => {
      if (!(await page.$(tid('aug-add-dialog')))) {
        await page.waitForSelector(tid('aug-add-user'), { visible: true });
        await page.click(tid('aug-add-user'));
      }
      await dialog(s, tid('aug-add-dialog'));
      // (Re-)fill the form: the phone screenshot reloads the page.
      await fill(s, '#aug-add-name', USER.name);
      await fill(s, '#aug-add-email', USER.email);
      await fill(s, '#aug-add-password', USER.password);
      await page.select(`${tid('aug-add-dialog')} select`, 'user');
    };
    await s.goto('/admin/users', { waitFor: tid('aug-users-table') });
    await s.idle();
    await open();
    await key('admin-add-user', { prepare: open });
    await open();
    await axe(s, 'admin-add-user');
    await noSidewaysScroll(s, 'admin-add-user');
    await open();
    await page.click(tid('aug-add-submit'));
    await gone(s, tid('aug-add-dialog'));
    await expectToast(s, new RegExp(`Added ${USER.name}`));
    await waitFor(() => page.$(`[data-testid="aug-user-row"][data-email="${USER.email}"]`), { what: 'the new row' });
    const found = (await api(base, adminToken, 'GET', `/api/v1/users/search?query=${encodeURIComponent(USER.email)}`)).users.find((u) => u.email === USER.email);
    if (!found || found.role !== 'user' || found.name !== USER.name) throw new Error(`stored user ${JSON.stringify(found)}`);
    userId = found.id;
  });

  await s.step('admin shares the mock model with everyone (Admin → Models)', async () => {
    const row = '[data-testid="admin-connections-models-model-row"][data-model-id="mock"]';
    const sw = '[data-testid="admin-connections-models-access-everyone"] button[role="switch"]';
    await s.goto('/admin/models', { waitFor: '[data-testid="admin-connections-models-models-page"]' });
    await waitFor(async () => !(await page.$('.ui-skeleton')), { what: 'models loaded' });
    await s.idle();
    await page.click(`${row} [data-testid="admin-connections-models-model-edit"]`);
    await dialog(s, '[data-testid="admin-connections-models-model-dialog"]');
    if ((await page.$eval(sw, (b) => b.getAttribute('aria-checked'))) !== 'false') throw new Error('mock is already shared');
    await page.$eval(sw, (b) => b.click());
    await waitFor(() => page.$eval(sw, (b) => b.getAttribute('aria-checked') === 'true'), { what: 'everyone on' });
    await page.$eval('[data-testid="admin-connections-models-model-save"]', (b) => b.click());
    await gone(s, '[data-testid="admin-connections-models-model-dialog"]');
    await waitFor(async () => /Everyone/.test(await page.$eval(row, (e) => e.innerText)), { what: 'row says Everyone' });
    const userIds = async () => (await api(base, await apiToken(base, USER), 'GET', '/api/models?refresh=true')).data.map((m) => m.id);
    await waitFor(async () => (await userIds()).includes('mock'), { what: 'mock offered to the user' });
  });

  await s.step('admin allows sharing chats by open link (default permissions)', async () => {
    const sw = '[data-testid="aug-defaults-editor"] [data-perm="sharing.open_chats"] [role="switch"]';
    await s.goto('/admin/groups', { waitFor: tid('aug-defaults-open') });
    await page.click(tid('aug-defaults-open'));
    await page.waitForSelector(tid('aug-defaults-editor'), { visible: true });
    await s.idle();
    if ((await page.$eval(sw, (b) => b.getAttribute('aria-checked'))) !== 'false') throw new Error('open links already allowed');
    await page.click(sw);
    await waitFor(() => page.$eval(sw, (b) => b.getAttribute('aria-checked') === 'true'), { what: 'switch on' });
    await page.$eval(tid('aug-save'), (b) => b.click());
    await expectToast(s, /Default permissions saved/);
    const perms = await api(base, adminToken, 'GET', '/api/v1/users/default/permissions');
    if (perms.sharing.open_chats !== true) throw new Error('open_chats not saved');
  });

  await s.step('admin signs out', () => signOut(s));

  // ---- 3. the new user signs in ---------------------------------------------------------------------------------

  await s.step('the new user signs in through /auth', async () => {
    await s.goto('/auth', { waitFor: '#email' });
    await page.type('#email', USER.email);
    await page.type('#password', USER.password);
    await key('auth', {
      prepare: async () => {
        await page.waitForSelector('#email', { visible: true });
        await fill(s, '#email', USER.email);
        await fill(s, '#password', USER.password);
      },
    });
    await axe(s, 'auth');
    await noSidewaysScroll(s, 'auth');
    await fill(s, '#email', USER.email);
    await fill(s, '#password', USER.password);
    await s.navigating(async () => {
      await page.click(tid('auth-submit'));
      await page.waitForSelector(tid('sidebar'), { visible: true, timeout: 20000 });
    });
    await s.idle();
    await waitFor(async () => /Nora Quill/.test(await page.$eval(tid('user-menu'), (e) => e.innerText + (e.getAttribute('aria-label') || ''))), { what: 'user menu names Nora' });
    userToken = await apiToken(base, USER);
    await s.browser.defaultBrowserContext().overridePermissions(s.BASE, ['clipboard-read', 'clipboard-write', 'clipboard-sanitized-write']);
  });

  // ---- 4. chat --------------------------------------------------------------------------------------------------

  await s.step('chat: the reply streams in word by word', async () => {
    await s.goto('/', { waitFor: sel.input });
    await waitFor(async () => /mock/.test(await page.$eval('[data-testid="model-picker"]', (e) => e.innerText)), { what: 'mock picked' });
    await send(s, Q1);
    await page.waitForSelector(sel.stop, { visible: true });
    // Sample the reply while it streams: it must grow over several distinct steps before it is done.
    const counts = [];
    await waitFor(
      async () => {
        const n = wordCount(await replyText(s, 0));
        if (n && n !== counts.at(-1)) counts.push(n);
        const st = await aiState(s);
        return st.n === 1 && !st.streaming && !(await page.$(sel.stop));
      },
      { timeout: 30000, interval: 40, what: 'the first reply to finish' },
    );
    if (counts.length < 4) throw new Error(`the reply did not arrive progressively: word counts seen ${counts.join(', ')}`);
    await waitPath(s, /^\/c\/[0-9a-f-]{36}$/);
    chatId = chatIdOf(s);
    await waitFor(async () => (await page.$eval(sel.title, (e) => e.textContent.trim())) !== '', { what: 'a title' });
    await s.idle();
    await key('thread');
    await axe(s, 'thread');
    await noSidewaysScroll(s, 'thread');
  });

  let partial;
  await s.step('chat: stop mid-reply keeps the partial, and the server stores what is shown', async () => {
    await page.waitForSelector(`${sel.input}:not([disabled])`, { visible: true });
    await send(s, Q2);
    await page.waitForSelector(sel.stop, { visible: true });
    const seen = await waitWords(s, 1, 8);
    await page.click(sel.stop);
    await waitReply(s, 2, 15000);
    partial = await replyText(s, 1);
    await sleep(800);
    if ((await replyText(s, 1)) !== partial) throw new Error('the reply kept growing after stop');
    const n = wordCount(partial);
    if (n < wordCount(seen) || n >= 150) throw new Error(`stopped reply shows ${n} words (${wordCount(seen)} before stop)`);
    await s.idle(800);
    const branch = await storedBranch(base, userToken, chatId);
    const last = branch.at(-1);
    if (last.role !== 'assistant' || !last.done) throw new Error('stored partial is not a finished answer');
    if (norm(last.content) !== norm(partial)) throw new Error(`stored partial (${wordCount(last.content)} words) differs from the shown one (${n} words)`);
  });

  let regenerated;
  await s.step('chat: regenerate gives a second version (2/2)', async () => {
    await action(s, sel.ai, -1, 'message-regenerate');
    await waitFor(async () => (await aiState(s)).streaming, { what: 'regenerating' });
    await waitReply(s, 2, 30000);
    await waitFor(async () => (await siblingPos(s, sel.ai, -1)) === '2/2', { what: 'version 2/2' });
    regenerated = await replyText(s, 1);
    if (regenerated === partial || wordCount(regenerated) <= wordCount(partial)) throw new Error('the regenerated version is not a new full reply');
    await action(s, sel.ai, -1, 'sibling-prev');
    await waitFor(async () => (await siblingPos(s, sel.ai, -1)) === '1/2', { what: 'version 1/2' });
    if ((await replyText(s, 1)) !== partial) throw new Error('version 1 is not the stopped partial');
    await action(s, sel.ai, -1, 'sibling-next');
    await waitFor(async () => (await replyText(s, 1)) === regenerated, { what: 'version 2 again' });
    await s.idle(800);
  });

  let editedAnswer;
  let firstAnswer;
  await s.step('chat: editing the first question starts a new branch', async () => {
    firstAnswer = await replyText(s, 0);
    await action(s, sel.user, 0, 'message-edit');
    const box = await page.waitForSelector('[data-testid="message-edit-form"] textarea', { visible: true });
    await box.click();
    await page.keyboard.down('Control');
    await page.keyboard.press('a');
    await page.keyboard.up('Control');
    await page.keyboard.type(Q1_EDITED);
    await page.click('[data-testid="message-edit-send"]');
    await waitFor(async () => (await texts(s, sel.user)).length === 1, { what: 'one question on the new branch' });
    await waitReply(s, 1, 30000);
    const users = await texts(s, sel.user);
    if (!users[0].startsWith(Q1_EDITED)) throw new Error(`question: ${users[0]}`);
    if ((await siblingPos(s, sel.user, 0)) !== '2/2') throw new Error(`edited question at ${await siblingPos(s, sel.user, 0)}`);
    editedAnswer = await replyText(s, 0);
    if (!editedAnswer) throw new Error('no answer on the new branch');
    await s.idle(800);
    await key('branches');
    await axe(s, 'branches');
    await noSidewaysScroll(s, 'branches');
  });

  await s.step('chat: switch branches and versions; the deep link brings back the same branch', async () => {
    await page.waitForSelector(sel.user, { visible: true });
    await action(s, sel.user, 0, 'sibling-prev');
    await waitFor(async () => (await texts(s, sel.user)).length === 2, { what: 'the original branch (two questions)' });
    const users = await texts(s, sel.user);
    if (!users[0].startsWith(Q1) || !users[1].startsWith(Q2)) throw new Error(`original questions: ${users}`);
    if ((await replyText(s, 0)) !== firstAnswer) throw new Error('the original first answer changed');
    if ((await siblingPos(s, sel.ai, -1)) !== '2/2' || (await replyText(s, 1)) !== regenerated) throw new Error('the original branch lost its chosen version');
    // Pick the stopped version, then reload the deep link: the same branch and version come back.
    await action(s, sel.ai, -1, 'sibling-prev');
    await waitFor(async () => (await replyText(s, 1)) === partial, { what: 'the partial version' });
    await s.idle(800);
    await s.goto(`/c/${chatId}`, { waitFor: sel.ai });
    await waitFor(async () => (await texts(s, sel.user)).length === 2 && (await replyText(s, 1)) === partial, { what: 'branch and version after reload' });
    if ((await siblingPos(s, sel.user, 0)) !== '1/2' || (await siblingPos(s, sel.ai, -1)) !== '1/2') throw new Error('positions after reload');
    const branch = await storedBranch(base, userToken, chatId);
    if (branch.length !== 4 || norm(branch[3].content) !== norm(partial)) throw new Error('stored current branch');
    // Back to the edited branch for the rest of the journey.
    await action(s, sel.user, 0, 'sibling-next');
    await waitFor(async () => (await texts(s, sel.user)).length === 1 && (await replyText(s, 0)) === editedAnswer, { what: 'the edited branch' });
    await s.idle(800);
    await s.goto(`/c/${chatId}`, { waitFor: sel.ai });
    await waitFor(async () => (await texts(s, sel.user)).length === 1 && (await siblingPos(s, sel.user, 0)) === '2/2', { what: 'edited branch after reload' });
  });

  // ---- 5. a file and its source ---------------------------------------------------------------------------------

  const lastBody = `${sel.ai}:last-of-type [data-testid="message-render"]`;
  await s.step('attach a file through the composer and ask about it: the reply cites it', async () => {
    const [chooser] = await Promise.all([page.waitForFileChooser(), page.click('[data-testid="composer-attach"]')]);
    await chooser.accept([factFile(FILE, `${FACT}\n`)]);
    await waitFor(() => page.$$eval('[data-testid="composer-file"]', (els) => els.length === 1 && els[0].dataset.status === 'ready'), { timeout: 30000, what: 'upload ready' });
    if ((await page.$eval('[data-testid="composer-file"] .composer-file-name', (e) => e.textContent)) !== FILE) throw new Error('file name');
    await send(s, 'What is the keeper\'s cat called?');
    await waitFor(async () => (await texts(s, sel.user)).length === 2, { what: 'the question' });
    await waitReply(s, 2, 30000);
    await waitFor(() => page.$(`${lastBody} [data-testid="mr-source-chip"]`), { what: 'source chip' });
    const chips = await page.$$eval(`${lastBody} [data-testid="mr-source-chip"]`, (els) => els.map((e) => e.innerText));
    if (!chips.some((c) => c.includes(FILE))) throw new Error(`chips: ${chips}`);
    if (await page.$('[data-testid="composer-file"]')) throw new Error('the draft kept the file');
    // The stored answer carries the source.
    const last = (await storedBranch(base, userToken, chatId)).at(-1);
    if (!JSON.stringify(last.sources || []).includes(FILE)) throw new Error(`stored sources ${JSON.stringify(last.sources)}`);
  });

  const openSources = async () => {
    if (await page.$('[data-testid="mr-sources-panel"]')) return;
    await page.waitForSelector(`${lastBody} [data-testid="mr-source-chip"]`, { visible: true });
    await page.click(`${lastBody} [data-testid="mr-source-chip"]`);
    await page.waitForSelector('[data-testid="mr-sources-panel"]', { visible: true });
    await sleep(400);
  };
  await s.step('the sources panel shows the passage; a reload keeps the source', async () => {
    await openSources();
    const passage = await page.$$eval('[data-testid="mr-source"]', (l) => l.map((p) => p.innerText).join(' | '));
    if (!passage.includes('Biscuit Thunder') || !passage.includes(FILE)) throw new Error(`panel: ${passage}`);
    await axe(s, 'sources-panel');
    await page.keyboard.press('Escape');
    await gone(s, '[data-testid="mr-sources-panel"]');
    await s.goto(`/c/${chatId}`, { waitFor: sel.ai });
    await waitFor(() => page.$(`${lastBody} [data-testid="mr-source-chip"]`), { what: 'source chip after reload' });
    await openSources();
    await key('sources', { prepare: openSources });
    await openSources();
    await axe(s, 'sources');
    await noSidewaysScroll(s, 'sources');
    await page.keyboard.press('Escape');
    await gone(s, '[data-testid="mr-sources-panel"]');
  });

  // ---- 6. sidebar: rename, pin, project -------------------------------------------------------------------------

  await s.step('sidebar: rename the chat', async () => {
    await openChatMenu(s, chatId);
    await choose(s, 'sidebar-action-rename');
    await page.waitForSelector('[data-testid="sidebar-rename-input"]', { visible: true });
    await page.keyboard.down('Control');
    await page.keyboard.press('KeyA');
    await page.keyboard.up('Control');
    await page.keyboard.type(TITLE);
    await page.keyboard.press('Enter');
    await waitFor(async () => (await page.$eval(`${rowSel(chatId)} .sidebar-chat-title`, (e) => e.textContent).catch(() => '')) === TITLE, { what: 'renamed row' });
    await waitFor(async () => (await page.$eval(sel.title, (e) => e.textContent.trim())) === TITLE, { what: 'header title' });
    await waitFor(async () => (await storedChat(base, userToken, chatId)).title === TITLE, { what: 'stored title' });
  });

  let folderId;
  await s.step('sidebar: create a project and move the chat into it', async () => {
    await page.click('[data-testid="sidebar-new-project"]');
    await page.waitForSelector('[data-testid="sidebar-project-name"]', { visible: true });
    await page.keyboard.type(PROJECT);
    await page.keyboard.press('Enter');
    await page.waitForSelector(folderSel(PROJECT), { visible: true });
    folderId = await waitFor(async () => (await api(base, userToken, 'GET', '/api/v1/folders/')).find((f) => f.name === PROJECT)?.id, { what: 'project stored' });
    await openChatMenu(s, chatId);
    await choose(s, 'sidebar-action-move');
    await page.waitForSelector('[data-testid="sidebar-pick-project"]', { visible: true });
    await sleep(250);
    await axe(s, 'move-dialog');
    const item = await waitFor(async () => {
      for (const h of await page.$$('[data-testid="sidebar-pick-project"] .sidebar-pick-item')) if ((await h.evaluate((e) => e.innerText.trim())) === PROJECT) return h;
      return null;
    }, { what: 'project in the picker' });
    await item.click();
    await waitFor(async () => (await storedChat(base, userToken, chatId)).folder_id === folderId, { what: 'folder_id stored' });
    await waitFor(async () => (await inProject()).includes(TITLE), { what: 'row inside the project' });
  });

  // The server unpins a chat that moves into a project (and lists pinned chats under Pinned only), so the chat is
  // pinned after the move: it keeps its project.
  await s.step('sidebar: pin the chat', async () => {
    await openChatMenu(s, chatId);
    await choose(s, 'sidebar-action-pin');
    await waitFor(async () => (await sectionTitles(s, 'sidebar-pinned')).includes(TITLE), { what: 'pinned row' });
    await waitFor(async () => (await api(base, userToken, 'GET', `/api/v1/chats/${chatId}/pinned`)) === true, { what: 'pinned on the server' });
  });

  await s.step('reload: title, pin and project persist (UI and server)', async () => {
    await s.goto(`/c/${chatId}`, { waitFor: sel.ai });
    await page.waitForSelector(folderSel(PROJECT), { visible: true });
    await waitFor(async () => (await sectionTitles(s, 'sidebar-pinned')).includes(TITLE), { what: 'pinned after reload' });
    await waitFor(async () => (await page.$eval(sel.title, (e) => e.textContent.trim())) === TITLE, { what: 'header title after reload' });
    const chat = await storedChat(base, userToken, chatId);
    if (chat.title !== TITLE || chat.pinned !== true || chat.folder_id !== folderId) throw new Error(`stored ${chat.title} ${chat.pinned} ${chat.folder_id}`);
    await s.idle();
    await key('sidebar', { prepare: async (size) => size === '390' && openDrawer(s) });
    await axe(s, 'sidebar');
    await noSidewaysScroll(s, 'sidebar');
    // Unpinned, the chat shows up inside its project again (the project was kept), also after a reload.
    await openChatMenu(s, chatId);
    await choose(s, 'sidebar-action-pin');
    await waitFor(async () => !(await sectionTitles(s, 'sidebar-pinned')).includes(TITLE) && (await inProject()).includes(TITLE), { what: 'back in the project' });
    await s.idle(800);
    await s.goto(`/c/${chatId}`, { waitFor: sel.ai });
    await waitFor(async () => (await inProject()).includes(TITLE), { what: 'in the project after reload' });
    const after = await storedChat(base, userToken, chatId);
    if (after.pinned !== false || after.folder_id !== folderId) throw new Error(`stored after unpin ${after.pinned} ${after.folder_id}`);
    // Pin it again for the rest of the journey.
    await openChatMenu(s, chatId);
    await choose(s, 'sidebar-action-pin');
    await waitFor(async () => (await sectionTitles(s, 'sidebar-pinned')).includes(TITLE), { what: 'pinned again' });
    await waitFor(async () => (await api(base, userToken, 'GET', `/api/v1/chats/${chatId}/pinned`)) === true, { what: 'pinned again on the server' });
  });

  // ---- 7. share -------------------------------------------------------------------------------------------------

  const openShare = async () => {
    await page.waitForSelector(tid('share-open'), { visible: true });
    if (!(await page.$(tid('share-dialog')))) await page.click(tid('share-open'));
    await page.waitForSelector(tid('share-dialog-body'), { visible: true });
    await s.idle();
    await sleep(250);
  };
  await s.step('share: create a public link and copy it', async () => {
    await openShare();
    await page.click(tid('share-create'));
    await page.waitForSelector(tid('share-link'), { visible: true });
    shareLink = await page.$eval(tid('share-link'), (e) => e.value);
    if (!shareLink.startsWith(`${s.BASE}/s/`)) throw new Error(`link ${shareLink}`);
    await expectToast(s, /Link created/);
    await page.click(tid('share-audience-anyone'));
    await waitFor(async () => {
      const grants = await api(base, userToken, 'GET', `/api/v1/chats/shared/${chatId}/access`);
      return grants.some((g) => g.principal_type === 'anyone' && g.principal_id === '*');
    }, { what: 'anyone grant stored' });
    await waitFor(() => page.$eval(tid('share-audience-anyone'), (e) => e.checked && !e.disabled), { what: 'anyone checked' });
    await page.bringToFront();
    await page.click(tid('share-copy'));
    await expectToast(s, /Link copied/);
    const copied = await page.evaluate(() => navigator.clipboard.readText());
    if (copied !== shareLink) throw new Error(`clipboard has ${copied}`);
    await s.navigating(() => key('share-dialog', { prepare: openShare }));
    await s.navigating(openShare);
    await axe(s, 'share-dialog');
    await noSidewaysScroll(s, 'share-dialog');
    await page.keyboard.press('Escape');
    await gone(s, tid('share-dialog'));
  });

  // ---- 8. the link, signed out -----------------------------------------------------------------------------------

  await s.step('signed out, the link shows the conversation without the shell', async () => {
    await signOut(s);
    const p = new URL(shareLink).pathname;
    await s.goto(p, { waitFor: tid('share-title') });
    const title = await page.$eval(tid('share-title'), (e) => e.textContent.trim());
    if (title !== TITLE) throw new Error(`shared title ${title}`);
    const qs = await page.$$eval(tid('share-message-user'), (els) => els.map((e) => e.innerText.replace(/^You asked:\s*/, '').trim()));
    if (qs.length !== 2 || !qs[0].startsWith(Q1_EDITED) || !qs[1].startsWith("What is the keeper's cat called?")) throw new Error(`questions ${JSON.stringify(qs)}`);
    const answers = await page.$$eval(`${tid('share-message-assistant')} [data-testid="message-render"]`, (els) => els.map((e) => e.innerText.trim()));
    if (answers.length !== 2 || norm(answers[0]) !== norm(editedAnswer)) throw new Error('shared answers');
    const chips = await page.$$eval(`${tid('share-message-assistant')} [data-testid="mr-source-chip"]`, (els) => els.map((e) => e.innerText));
    if (!chips.some((c) => c.includes(FILE))) throw new Error(`shared sources: ${chips}`);
    if (await page.$(tid('sidebar'))) throw new Error('the shared page shows the app shell');
    await s.idle();
    await key('shared-page');
    await axe(s, 'shared-page');
    await noSidewaysScroll(s, 'shared-page');
  });
} catch (err) {
  await finish(s, err);
}
await finish(s);
