// Main journey, keyboard only: after each page load nothing is clicked; only Tab / Shift+Tab, Enter, Space, arrow
// keys, Escape, typing and the app's shortcuts (Ctrl+Shift+O new chat, Ctrl+K search, Ctrl+/ command palette).
// At every key press that moves focus the test checks that an element has focus, shows it (an outline or a
// box-shadow from :focus-visible, on the control or the box drawn around it) and has an accessible name.
//
//  0. Seed (API, not under test here; main.mjs does it through the admin UI): a user, the `mock` model shared with
//     everyone, sharing chats by open link allowed.
//  1. Sign in on /auth: Tab to the email and password fields, type, Enter.
//  2. Ctrl+Shift+O: a new chat; type a question, Enter; the reply streams.
//  3. Ask a second question; Tab to Stop and press Enter: the reply stops and stays as it was.
//  4. Shift+Tab back to the reply's Regenerate, Enter: a second version (2/2); the version controls (Enter) go to 1/2.
//  5. Sidebar row menu: reach the chat's row, Tab to its actions button, Enter, arrow to Rename, type the new title,
//     Enter; open the menu again, Enter on Pin. A reload keeps title and pin.
//  6. Share: Tab to "Share chat", Enter; Create link (Enter), arrow keys to "Anyone with the link", Copy (Enter):
//     the clipboard has the link and the server the open grant; Escape closes and focus returns to the button.
//  7. Ctrl+K finds the chat by title (Enter opens it); Ctrl+/ runs "Share this chat"; Escape.
import { launch, finish, shots, axe, noSidewaysScroll, apiToken, api, waitFor, waitPath, sleep, SIZES_3 } from '../lib.mjs';
import { sel, texts, replyText, wordCount, waitWords, aiState, waitReply, chatIdOf, siblingPos } from '../chat-thread/lib/thread.mjs';
import { SHOTS, TAG, combo, focusInfo, expectToast, storedChat, norm, rowSel, sectionTitles } from './lib/main.mjs';

const base = process.argv[2];
const s = await launch(base, { tag: 'journey:main-keyboard', out: SHOTS });
const { page } = s;

const USER = { name: `Kim Keys ${TAG}`, email: `kim-${TAG}@atrium.test`, password: `kim-pass-${TAG}` };
const Q1 = 'How do tides work?';
const Q2 = 'Tell me a long story about the moon';
const TITLE = `Tides by keyboard ${TAG}`;
const tid = (id) => `[data-testid="${id}"]`;

/** Focus problems seen in the current step (thrown at its end, all at once). */
let problems = [];
const describe = (f) => (f.none ? '<nothing focused>' : `${f.tag}${f.id ? `#${f.id}` : ''}${f.testid ? `[${f.testid}]` : ''} "${f.name}"`);

/** Check the focused element: present, visibly focused, named. Returns its info. */
async function checkFocus(why) {
  const f = await focusInfo(s);
  if (f.none) problems.push(`${why}: nothing has focus`);
  else {
    if (!f.visible) problems.push(`${why}: no visible focus on ${describe(f)}`);
    if (!f.name) problems.push(`${why}: no accessible name on ${describe(f)}`);
  }
  return f;
}

function flush(step) {
  const p = [...new Set(problems)];
  problems = [];
  if (p.length) throw new Error(`${step}: focus problems:\n  ${p.join("\n  ")}`);
}

/** Press a key and check the focus it lands on. */
async function press(k, why = k) {
  await page.keyboard.press(k);
  await sleep(60);
  return checkFocus(why);
}

/**
 * Tab (or Shift+Tab) until `match(focusInfo)` (no key at all if the focus is there already); every stop on the way is
 * checked. Tabbing past the end of the page leaves it for the browser's own UI: no focus for one stop is fine there,
 * as long as the next one is the page's first (or last) control again.
 */
async function tabTo(match, { back = false, max = 80, what = 'target' } = {}) {
  const now = await focusInfo(s);
  if (!now.none && match(now)) return checkFocus(what);
  const seen = [];
  let left = false;
  for (let i = 0; i < max; i++) {
    if (back) await page.keyboard.down('Shift');
    await page.keyboard.press('Tab');
    if (back) await page.keyboard.up('Shift');
    await sleep(40);
    const why = `${back ? 'Shift+Tab' : 'Tab'} towards ${what}`;
    const f = await focusInfo(s);
    seen.push(describe(f));
    if (f.none) {
      if (left) problems.push(`${why}: nothing has focus twice in a row`);
      left = true;
      continue;
    }
    if (left) {
      const edge = await page.evaluate((b) => {
        const all = [...document.querySelectorAll('a[href], button, input, select, textarea, [tabindex]')].filter(
          (e) => e.tabIndex >= 0 && !e.disabled && e.getClientRects().length && getComputedStyle(e).visibility !== 'hidden',
        );
        return document.activeElement === (b ? all.at(-1) : all[0]);
      }, back);
      if (!edge) problems.push(`${why}: focus was lost before ${describe(f)}`);
      left = false;
    }
    await checkFocus(why);
    if (match(f)) return f;
  }
  throw new Error(`${what} not reached by ${back ? 'Shift+Tab' : 'Tab'} in ${max} stops; went through: ${seen.slice(-25).join(' → ')}`);
}

const isTid = (id) => (f) => f.testid === id;
const step = (name, fn) =>
  s.step(name, async () => {
    problems = [];
    await fn();
    flush(name);
  });

let token;
let chatId;
try {
  // ---- 0. seed ---------------------------------------------------------------------------------------------------
  await s.step('seed: a user who may chat and share by open link (API)', async () => {
    // The admin side of the journey runs through the admin UI in main.mjs; here it is only the starting point.
    const admin = await apiToken(base);
    await api(base, admin, 'POST', '/api/v1/auths/add', { ...USER, role: 'user' });
    await api(base, admin, 'POST', '/api/v1/models/model/access/update', { id: 'mock', access_grants: [{ principal_type: 'user', principal_id: '*', permission: 'read' }] });
    const perms = await api(base, admin, 'GET', '/api/v1/users/default/permissions');
    await api(base, admin, 'POST', '/api/v1/users/default/permissions', { ...perms, sharing: { ...perms.sharing, open_chats: true } });
    token = await apiToken(base, USER);
    await s.browser.defaultBrowserContext().overridePermissions(s.BASE, ['clipboard-read', 'clipboard-write', 'clipboard-sanitized-write']);
  });

  // ---- 1. sign in ------------------------------------------------------------------------------------------------
  await step('sign in with the keyboard', async () => {
    await s.goto('/auth', { waitFor: '#email' });
    await tabTo((f) => f.id === 'email', { what: 'the email field' });
    await page.keyboard.type(USER.email);
    await tabTo((f) => f.id === 'password', { what: 'the password field' });
    await page.keyboard.type(USER.password);
    await s.navigating(async () => {
      await page.keyboard.press('Enter');
      await page.waitForSelector(tid('sidebar'), { visible: true, timeout: 20000 });
    });
    await s.idle();
  });

  // ---- 2. chat -----------------------------------------------------------------------------------------------------
  await step('Ctrl+Shift+O, type a question, Enter: the reply streams', async () => {
    await combo(s, ['Control', 'Shift', 'KeyO']);
    await waitPath(s, /^\/$/);
    await page.waitForSelector(`${sel.input}:not([disabled])`, { visible: true });
    let f = await focusInfo(s);
    if (f.id !== 'composer-input') f = await tabTo((x) => x.id === 'composer-input', { what: 'the composer' });
    await checkFocus('composer');
    await page.keyboard.type(Q1);
    await page.keyboard.press('Enter');
    await waitWords(s, 0, 5);
    await waitReply(s, 1, 30000);
    await waitPath(s, /^\/c\/[0-9a-f-]{36}$/);
    chatId = chatIdOf(s);
    await checkFocus('after sending');
  });

  // ---- 3. stop -------------------------------------------------------------------------------------------------------
  let partial;
  await step('Tab to Stop, Enter: the reply stops where it was', async () => {
    const f = await focusInfo(s);
    if (f.id !== 'composer-input') throw new Error(`focus after sending is on ${describe(f)}, not the composer`);
    await page.keyboard.type(Q2);
    await page.keyboard.press('Enter');
    await page.waitForSelector(sel.stop, { visible: true });
    await tabTo(isTid('composer-stop'), { what: 'Stop', max: 10 });
    await waitWords(s, 1, 6);
    await press('Enter', 'Enter on Stop');
    await waitReply(s, 2, 15000);
    partial = await replyText(s, 1);
    await sleep(800);
    if ((await replyText(s, 1)) !== partial) throw new Error('the reply kept growing after stop');
    if (wordCount(partial) >= 150) throw new Error(`stop did not stop early (${wordCount(partial)} words)`);
    await s.idle(800);
    const chat = await storedChat(base, token, chatId);
    if (norm(chat.chat.history.messages[chat.chat.history.currentId].content) !== norm(partial)) throw new Error('stored partial differs from the shown one');
    await checkFocus('after stop');
  });

  // ---- 4. regenerate and versions -------------------------------------------------------------------------------------
  await step('Shift+Tab to Regenerate, Enter: a second version; the version controls switch back', async () => {
    const lastRegen = async () =>
      page.evaluate(() => {
        const rows = document.querySelectorAll('[data-testid="message-assistant"]');
        return rows[rows.length - 1]?.contains(document.activeElement) && document.activeElement.dataset.testid === 'message-regenerate';
      });
    await tabTo(isTid('message-regenerate'), { back: true, what: 'Regenerate', max: 40 });
    if (!(await lastRegen())) throw new Error('reached a Regenerate that is not the last reply\'s');
    await press('Enter', 'Enter on Regenerate');
    await waitFor(async () => (await aiState(s)).streaming, { what: 'regenerating' });
    await waitReply(s, 2, 30000);
    await waitFor(async () => (await siblingPos(s, sel.ai, -1)) === '2/2', { what: 'version 2/2' });
    await checkFocus('after regenerate');
    const second = await replyText(s, 1);
    await tabTo(isTid('sibling-prev'), { back: true, what: 'previous version', max: 40 });
    await press('Enter', 'Enter on previous version');
    await waitFor(async () => (await siblingPos(s, sel.ai, -1)) === '1/2', { what: 'version 1/2' });
    if ((await replyText(s, 1)) !== partial) throw new Error('version 1 is not the stopped reply');
    await checkFocus('after switching version');
    await tabTo(isTid('sibling-next'), { what: 'next version', max: 5 });
    await press('Enter', 'Enter on next version');
    await waitFor(async () => (await replyText(s, 1)) === second, { what: 'version 2 again' });
    await s.idle(800);
  });

  // ---- 5. sidebar row menu ----------------------------------------------------------------------------------------------
  const toRowMenu = async () => {
    const onRow = (f) => f.testid === 'sidebar-chat' && f.tag === 'a';
    let f = await focusInfo(s);
    if (!(await page.evaluate((cs) => document.activeElement?.closest('li')?.querySelector(cs) !== null && document.activeElement?.closest('[data-testid="sidebar-panel"]') !== null, `a[data-chat-id]`))) {
      f = await tabTo(onRow, { back: true, what: 'the chat row', max: 120 });
    }
    // The row of this chat (rows of other chats would be a wrong turn).
    const id = await page.evaluate(() => document.activeElement.closest('li').querySelector('a[data-chat-id]').dataset.chatId);
    if (id !== chatId) throw new Error(`reached the row of ${id}`);
    if (f.testid !== 'sidebar-chat-menu') await tabTo(isTid('sidebar-chat-menu'), { what: 'the row actions', max: 2 });
    await press('Enter', 'Enter on the row actions');
    await page.waitForSelector('[role="menu"]', { visible: true });
    await sleep(100);
    return checkFocus('menu open');
  };
  await step('rename the chat from the sidebar row menu', async () => {
    const first = await toRowMenu();
    if (first.role !== 'menuitem') throw new Error(`menu opened with focus on ${describe(first)}`);
    let f = first;
    for (let i = 0; i < 6 && f.testid !== 'sidebar-action-rename'; i++) f = await press('ArrowDown');
    if (f.testid !== 'sidebar-action-rename') throw new Error('Rename not reached with the arrow keys');
    await press('Enter', 'Enter on Rename');
    await page.waitForSelector('[data-testid="sidebar-rename-input"]', { visible: true });
    f = await checkFocus('rename field');
    if (f.testid !== 'sidebar-rename-input') throw new Error(`rename field not focused (${describe(f)})`);
    await combo(s, ['Control', 'KeyA']);
    await page.keyboard.type(TITLE);
    await press('Enter', 'Enter in the rename field');
    await waitFor(async () => (await page.$eval(`${rowSel(chatId)} .sidebar-chat-title`, (e) => e.textContent).catch(() => '')) === TITLE, { what: 'renamed row' });
    await waitFor(async () => (await storedChat(base, token, chatId)).title === TITLE, { what: 'stored title' });
    await checkFocus('after renaming');
  });

  await step('pin the chat from the sidebar row menu', async () => {
    const f = await toRowMenu();
    if (f.testid !== 'sidebar-action-pin') throw new Error(`first menu item is ${describe(f)}, not Pin`);
    await press('Enter', 'Enter on Pin');
    await waitFor(async () => (await sectionTitles(s, 'sidebar-pinned')).includes(TITLE), { what: 'pinned row' });
    await waitFor(async () => (await api(base, token, 'GET', `/api/v1/chats/${chatId}/pinned`)) === true, { what: 'pinned on the server' });
    await sleep(300);
    await checkFocus('after pinning');
  });

  await step('reload: the title and the pin are kept', async () => {
    await s.goto(`/c/${chatId}`, { waitFor: sel.ai });
    await waitFor(async () => (await sectionTitles(s, 'sidebar-pinned')).includes(TITLE), { what: 'pinned after reload' });
    await waitFor(async () => (await page.$eval(sel.title, (e) => e.textContent.trim())) === TITLE, { what: 'title after reload' });
  });

  // ---- 6. share --------------------------------------------------------------------------------------------------------
  let link;
  /** After a reload (the phone screenshot reloads the page): the dialog open again by keyboard, focus on Copy link. */
  const reopen = async () => {
    if (!(await page.$(tid('share-dialog')))) {
      await page.waitForSelector(tid('share-open'), { visible: true });
      await tabTo(isTid('share-open'), { what: 'Share chat', max: 60 });
      await page.keyboard.press('Enter');
      await page.waitForSelector(tid('share-dialog-body'), { visible: true });
      await s.idle();
      await sleep(300);
    }
    if ((await focusInfo(s)).testid !== 'share-copy') await tabTo(isTid('share-copy'), { what: 'Copy link', max: 20 });
  };
  await step('share dialog: create an open link and copy it, by keyboard', async () => {
    await tabTo(isTid('share-open'), { what: 'Share chat', max: 60 });
    await press('Enter', 'Enter on Share chat');
    await page.waitForSelector(tid('share-dialog-body'), { visible: true });
    await s.idle();
    await sleep(250);
    await checkFocus('share dialog open');
    await tabTo(isTid('share-create'), { what: 'Create link', max: 10 });
    await press('Enter', 'Enter on Create link');
    await page.waitForSelector(tid('share-link'), { visible: true });
    link = await page.$eval(tid('share-link'), (e) => e.value);
    await expectToast(s, /Link created/);
    await checkFocus('after creating the link');
    // The audience is a radio group: Tab into it, arrows move the choice.
    let f = await tabTo((x) => x.tag === 'input' && /^share-audience-/.test(x.testid), { what: 'the audience', max: 15 });
    for (let i = 0; i < 4 && !(await page.$eval(tid('share-audience-anyone'), (e) => e.checked)); i++) f = await press('ArrowDown');
    if (!(await page.$eval(tid('share-audience-anyone'), (e) => e.checked))) throw new Error(`arrows did not reach "Anyone" (${describe(f)})`);
    await waitFor(async () => (await api(base, token, 'GET', `/api/v1/chats/shared/${chatId}/access`)).some((g) => g.principal_type === 'anyone'), { what: 'anyone grant stored' });
    await waitFor(() => page.$eval(tid('share-audience-anyone'), (e) => e.checked && !e.disabled && document.activeElement === e), { what: 'saved, focus kept on the radio' });
    await checkFocus('after choosing Anyone');
    const back = !(await page.evaluate(() => {
      const copy = document.querySelector('[data-testid="share-copy"]');
      return !!(copy && document.activeElement.compareDocumentPosition(copy) & Node.DOCUMENT_POSITION_FOLLOWING);
    }));
    await tabTo(isTid('share-copy'), { back, what: 'Copy link', max: 20 });
    await press('Enter', 'Enter on Copy link');
    await expectToast(s, /Link copied/);
    if ((await page.evaluate(() => navigator.clipboard.readText())) !== link) throw new Error('clipboard');
    await s.idle();
    await shots(s, SHOTS, 'main-keyboard-share', {
      sizes: SIZES_3,
      prepare: async () => {
        await page.waitForSelector(tid('share-open'), { visible: true });
        await reopen();
      },
    });
    await reopen();
    await axe(s, 'keyboard-share');
    await noSidewaysScroll(s, 'keyboard-share');
    await reopen();
    await press('Escape', 'Escape in the share dialog');
    await waitFor(async () => !(await page.$(tid('share-dialog'))), { what: 'dialog closed' });
    const f2 = await checkFocus('after closing the dialog');
    if (f2.testid !== 'share-open') throw new Error(`focus after closing is on ${describe(f2)}`);
  });

  // ---- 7. palettes ---------------------------------------------------------------------------------------------------
  await step('Ctrl+K finds the chat; Ctrl+/ runs "Share this chat"', async () => {
    await combo(s, ['Control', 'Shift', 'KeyO']);
    await waitPath(s, /^\/$/);
    await combo(s, ['Control', 'KeyK']);
    await page.waitForSelector('[role="dialog"] input', { visible: true });
    await sleep(200);
    await checkFocus('search palette');
    await page.keyboard.type(TITLE);
    await waitFor(async () => (await page.evaluate(() => document.querySelector('[role="dialog"]')?.innerText || '')).includes(TITLE), { what: 'the chat in the results' });
    await sleep(300);
    await s.navigating(() => page.keyboard.press('Enter'));
    await waitPath(s, new RegExp(`^/c/${chatId}$`));
    await page.waitForSelector(sel.ai, { visible: true });
    await checkFocus('after opening from search');
    await combo(s, ['Control', 'Slash']);
    await page.waitForSelector('[role="dialog"] input', { visible: true });
    await sleep(200);
    await checkFocus('command palette');
    await page.keyboard.type('Share this chat');
    await sleep(250);
    await page.keyboard.press('Enter');
    await page.waitForSelector(tid('share-dialog-body'), { visible: true });
    await page.waitForSelector(tid('share-link'), { visible: true });
    if ((await page.$eval(tid('share-link'), (e) => e.value)) !== link) throw new Error('the dialog shows another link');
    await sleep(250);
    await checkFocus('share dialog from the palette');
    await press('Escape', 'Escape');
    await waitFor(async () => !(await page.$(tid('share-dialog'))), { what: 'dialog closed' });
    await checkFocus('after closing');
    if ((await texts(s, sel.user)).length !== 2) throw new Error('the chat changed');
  });
} catch (err) {
  await finish(s, err);
}
await finish(s);
