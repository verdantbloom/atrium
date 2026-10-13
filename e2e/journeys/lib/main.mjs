// Helpers of the main journey (main.mjs, main-keyboard.mjs). Not a test: e2e.sh only runs e2e/journeys/*.mjs.
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { api, sleep, waitFor, waitStill } from '../../lib.mjs';

export const SHOTS = process.env.ATRIUM_SHOTS || new URL('../../../../reports/atrium-journeys', import.meta.url).pathname;

/** A short tag that keeps one run's names apart (the backend is fresh per file, but the tag also shows in shots). */
export const TAG = Date.now().toString(36).slice(-5);

export const bodyText = (s) => s.page.evaluate(() => document.body.innerText);

export async function expectText(s, re, timeout = 15000) {
  await waitFor(async () => re.test(await bodyText(s)), { timeout, what: `text ${re}` });
}

export async function expectToast(s, re, timeout = 15000) {
  await waitFor(() => s.page.$$eval('.ui-toast', (els, src) => els.some((e) => new RegExp(src).test(e.innerText)), re.source), { timeout, what: `toast ${re}` });
}

/** Wait for an element and a moment for a kit modal's fade-in (axe flags colours mid-fade). */
export async function dialog(s, sel) {
  await s.page.waitForSelector(sel, { visible: true });
  await sleep(300);
}

export const gone = (s, sel, what = `${sel} gone`) => waitFor(async () => !(await s.page.$(sel)), { what });

/** Replace a field's text. */
export async function fill(s, sel, text) {
  await s.page.click(sel);
  await s.page.keyboard.down('Control');
  await s.page.keyboard.press('a');
  await s.page.keyboard.up('Control');
  await s.page.keyboard.press('Backspace');
  if (text) await s.page.type(sel, text);
}

/** Press a key combination (`['Control', 'Shift', 'KeyO']`). */
export async function combo(s, keys) {
  for (const k of keys.slice(0, -1)) await s.page.keyboard.down(k);
  await s.page.keyboard.press(keys.at(-1));
  for (const k of keys.slice(0, -1).reverse()) await s.page.keyboard.up(k);
}

/** A small text file with a distinctive fact, written to a temp dir; returns its path. */
export function factFile(name, content) {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'atrium-main-'));
  const p = path.join(dir, name);
  fs.writeFileSync(p, content);
  return p;
}

/** The stored chat (as the user's token sees it). */
export const storedChat = (base, token, id) => api(base, token, 'GET', `/api/v1/chats/${id}`);

/** The messages of the stored chat's current branch, root first. */
export async function storedBranch(base, token, id) {
  const chat = await storedChat(base, token, id);
  const msgs = chat.chat.history.messages;
  const out = [];
  for (let m = msgs[chat.chat.history.currentId]; m; m = m.parentId ? msgs[m.parentId] : null) out.unshift(m);
  return out;
}

export const norm = (t) => (t || '').replace(/\s+/g, ' ').trim();

// ---- sidebar ---------------------------------------------------------------------------------------------------

export const PANEL = '[data-testid="sidebar-panel"]';
export const rowSel = (id) => `${PANEL} a[data-chat-id="${id}"]`;
export const folderSel = (name) => `${PANEL} [data-testid="sidebar-folder"][data-folder-name="${name}"]`;

/** Titles of the chat rows inside a sidebar section (`sidebar-chats`, `sidebar-pinned`, `sidebar-projects`). */
export const sectionTitles = (s, section) =>
  s.page.$$eval(`${PANEL} [data-testid="${section}"] [data-testid="sidebar-chat"]`, (els) => els.map((e) => e.querySelector('.sidebar-chat-title').textContent));

/** Open the phone drawer if the shell has one closed. */
export async function openDrawer(s) {
  if (!(await s.page.$('[data-testid="drawer-open"]'))) return;
  if (!(await s.page.$('.shell[data-drawer="open"]'))) await s.page.click('[data-testid="drawer-open"]');
  await s.page.waitForSelector('.shell[data-drawer="open"]');
  await s.page.mouse.move(380, 830);
  await waitStill(s, '[data-testid="user-menu"]');
}

/** Open a chat row's actions menu (hover shows the button). */
export async function openChatMenu(s, id) {
  await s.page.waitForSelector(rowSel(id), { visible: true });
  await s.page.$eval(rowSel(id), (e) => e.scrollIntoView({ block: 'center' }));
  await s.page.hover(rowSel(id));
  const btn = await s.page.evaluateHandle((sel) => document.querySelector(sel).closest('li').querySelector('[data-testid="sidebar-chat-menu"]'), rowSel(id));
  await btn.click();
}

export async function choose(s, testId) {
  await s.page.waitForSelector(`[data-testid="${testId}"]`, { visible: true });
  await s.page.click(`[data-testid="${testId}"]`);
}

// ---- focus (keyboard pass) -------------------------------------------------------------------------------------

/**
 * What has focus, and whether it shows it: the focused element (not <body>), its accessible name (aria-label,
 * aria-labelledby, a <label>, its text, title or placeholder), and a visible indicator (an outline wider than 0 or a
 * box-shadow from :focus-visible, on the element or, for a hidden native control such as a radio, its label).
 */
export const focusInfo = (s) =>
  s.page.evaluate(() => {
    const el = document.activeElement;
    if (!el || el === document.body || el === document.documentElement) return { none: true };
    const textOf = (n) => (n ? (n.innerText || n.textContent || '').replace(/\s+/g, ' ').trim() : '');
    let name = el.getAttribute('aria-label') || '';
    if (!name && el.getAttribute('aria-labelledby')) {
      name = el.getAttribute('aria-labelledby').split(/\s+/).map((id) => textOf(document.getElementById(id))).join(' ').trim();
    }
    if (!name && el.labels && el.labels.length) name = textOf(el.labels[0]);
    if (!name && !['INPUT', 'TEXTAREA', 'SELECT'].includes(el.tagName)) name = textOf(el);
    if (!name) name = el.getAttribute('title') || el.getAttribute('placeholder') || '';
    const shows = (n) => {
      if (!n) return false;
      const st = getComputedStyle(n);
      const outline = st.outlineStyle !== 'none' && parseFloat(st.outlineWidth) > 0;
      const shadow = st.boxShadow && st.boxShadow !== 'none';
      return outline || shadow;
    };
    // The control's own ring, or one drawn by a box around it (a hidden radio's option card, the composer's box):
    // the nearest few ancestors, not counting surfaces that always have a shadow (dialogs, menus, popovers).
    let visible = false;
    if (el.matches(':focus-visible')) {
      visible = shows(el);
      for (let p = el.parentElement, i = 0; !visible && p && i < 3; p = p.parentElement, i++) {
        if (p.matches('[role="dialog"], [role="menu"], [role="listbox"], .ui-modal, .ui-popover, .ui-menu')) break;
        visible = shows(p);
      }
    }
    const r = el.getBoundingClientRect();
    return {
      tag: el.tagName.toLowerCase(),
      role: el.getAttribute('role') || '',
      testid: el.getAttribute('data-testid') || el.closest('[data-testid]')?.getAttribute('data-testid') || '',
      id: el.id || '',
      name: name.slice(0, 80),
      visible,
      onScreen: r.width > 0 && r.height > 0,
    };
  });
