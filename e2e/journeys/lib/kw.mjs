// Helpers shared by the knowledge and workspace journeys (files in journeys/lib/ are not run as tests).
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { sleep, waitFor } from '../../lib.mjs';

export const SHOTS = process.env.ATRIUM_SHOTS || new URL('../../../../reports/atrium-journeys', import.meta.url).pathname;
export const INPUT = '#composer-input';
const LAST_REPLY = '[data-testid="message-assistant"]:last-of-type';

export const count = (s, sel) => s.page.$$eval(sel, (els) => els.length);
export const inputValue = (s) => s.page.$eval(INPUT, (el) => el.value);
export const bodyText = (s) => s.page.evaluate(() => document.body.innerText);

/** Wait until the page's text matches `re`. */
export async function expectText(s, re, timeout = 15000) {
  await waitFor(async () => re.test(await bodyText(s)), { timeout, what: `text ${re}` });
}

/** Wait for a toast whose text matches `re`. */
export async function expectToast(s, re, timeout = 15000) {
  await waitFor(() => s.page.$$eval('.ui-toast', (els, src) => els.some((e) => new RegExp(src).test(e.innerText)), re.source), {
    timeout,
    what: `toast ${re}`,
  });
}

/** A temp file with this content; returns its path. */
export function tempFile(name, content) {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'atrium-journey-'));
  const p = path.join(dir, name);
  fs.writeFileSync(p, content);
  return p;
}

/** Record the body of every completion request the page sends (to check what the UI put in it). */
export function recordCompletions(s) {
  const list = [];
  s.page.on('request', (r) => {
    if (r.method() === 'POST' && new URL(r.url()).pathname === '/api/chat/completions') {
      try {
        list.push(JSON.parse(r.postData() || '{}'));
      } catch {}
    }
  });
  return list;
}

/** A page load of a new chat; waits for the composer and the socket. */
export async function newChat(s) {
  await s.goto('/', { waitFor: INPUT });
  await waitFor(() => s.page.$eval('[data-testid="socket-status"]', (e) => e.dataset.state === 'ok').catch(() => false), { what: 'socket connected' });
  await s.idle();
}

/** Click into the composer and type (key by key, like a user). */
export async function typeIn(s, text) {
  await s.page.click(INPUT);
  await s.page.keyboard.type(text);
}

/** Send what the composer holds: Enter on a desktop, the send button on a touch screen. */
export async function sendDraft(s) {
  if (await s.page.evaluate(() => matchMedia('(pointer: coarse)').matches)) {
    await s.page.waitForSelector('[data-testid="composer-send"]:not([disabled])', { visible: true });
    await s.page.click('[data-testid="composer-send"]');
  } else {
    await s.page.keyboard.press('Enter');
  }
}

/** Wait until no reply is streaming and the composer offers Send again. */
export async function replyDone(s, timeout = 40000) {
  await waitFor(
    async () =>
      (await count(s, '[data-testid="composer-stop"]')) === 0 &&
      (await count(s, '[data-testid="message-assistant"]')) > 0 &&
      (await s.page.$$eval('[data-testid="message-assistant"]', (els) => els.every((e) => e.dataset.streaming !== 'true'))),
    { timeout, what: 'the reply to finish' },
  );
}

/** The last reply's source chips (titles) and its "N sources" button text. */
export const lastSources = (s) =>
  s.page.$eval(LAST_REPLY, (e) => ({
    chips: [...e.querySelectorAll('[data-testid="mr-source-chip"] .truncate')].map((c) => c.textContent.trim()),
    all: e.querySelector('[data-testid="mr-sources-all"]')?.textContent.trim() || null,
  }));

/** Open the last reply's sources panel; returns the panel's text (titles and passages). */
export async function openSources(s) {
  await s.page.click(`${LAST_REPLY} [data-testid="mr-sources-all"]`);
  await s.page.waitForSelector('[data-testid="mr-sources-panel"]', { visible: true });
  await sleep(400); // the sheet slides in: let it settle before reading colours or taking a picture
  return s.page.$eval('[data-testid="mr-sources-panel"]', (e) => e.innerText);
}

export async function closeSources(s) {
  await s.page.keyboard.press('Escape');
  await waitFor(async () => !(await s.page.$('[data-testid="mr-sources-panel"]')), { what: 'sources panel closed' });
}

/** Chips on the user messages (attached files and knowledge), all rows. */
export const userChips = (s) => s.page.$$eval('[data-testid="message-user"] .chat-thread-files .truncate', (els) => els.map((e) => e.textContent.trim()));

/** The stored chat's messages (server truth), oldest first. */
export async function storedMessages(api, base, token, chatId) {
  const chat = await api(base, token, 'GET', `/api/v1/chats/${chatId}`);
  return Object.values(chat.chat.history.messages).sort((a, b) => a.timestamp - b.timestamp);
}
