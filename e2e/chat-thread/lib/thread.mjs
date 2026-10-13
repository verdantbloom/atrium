// Helpers shared by the chat-thread e2e tests (not a test itself: e2e.sh only runs e2e/chat-thread/*.mjs).
import { waitFor, api, sleep } from '../../lib.mjs';
import { randomUUID } from 'node:crypto';

export const SHOTS = process.env.ATRIUM_SHOTS || new URL('../../../../reports/atrium-chat-thread', import.meta.url).pathname;

export const sel = {
  input: '#composer-input',
  user: '[data-testid="message-user"]',
  ai: '[data-testid="message-assistant"]',
  stop: '[data-testid="composer-stop"]',
  title: '[data-testid="chat-title"]',
};

/**
 * Type a message in the composer and send it: Enter on a desktop; on a touch screen (the phone viewport) Enter adds a
 * line, so the send button.
 */
export async function send(s, text) {
  await s.page.waitForSelector(`${sel.input}:not([disabled])`, { visible: true });
  await s.page.click(sel.input);
  await s.page.type(sel.input, text);
  if (await s.page.evaluate(() => matchMedia('(pointer: coarse)').matches)) {
    await s.page.waitForSelector('[data-testid="composer-send"]:not([disabled])', { visible: true });
    await s.page.click('[data-testid="composer-send"]');
  } else {
    await s.page.keyboard.press('Enter');
  }
}

/** Texts of the visible messages, in order. */
export const texts = (s, which) => s.page.$$eval(which, (els) => els.map((e) => e.innerText.trim()));

/**
 * The reply text of the `index`-th answer (negative counts from the end): its rendered body only, without the model
 * label, "writing…" or the waiting indicator of the row around it. '' while nothing has arrived.
 */
export const replyText = (s, index) =>
  s.page.$$eval(
    sel.ai,
    (els, i) => {
      const el = els[i < 0 ? els.length + i : i];
      const body = el?.querySelector('[data-testid="message-render"]');
      return body ? body.innerText.trim() : '';
    },
    index,
  );

/** Words in a text ('' has none). */
export const wordCount = (t) => (t.trim() ? t.trim().split(/\s+/).length : 0);

/** Wait until the `index`-th answer shows at least `n` words of reply text; returns that text. */
export const waitWords = (s, index, n, timeout = 20000) =>
  waitFor(
    async () => {
      const t = await replyText(s, index);
      return wordCount(t) >= n ? t : null;
    },
    { timeout, interval: 50, what: `${n} streamed words in answer ${index}` },
  );

/** Number of assistant messages, and whether the last one is still streaming. */
export async function aiState(s) {
  return s.page.$$eval(sel.ai, (els) => ({ n: els.length, streaming: els.length ? els[els.length - 1].dataset.streaming === 'true' : false }));
}

/** Wait until there are `n` answers on screen and none is streaming. */
export async function waitReply(s, n, timeout = 30000) {
  await waitFor(
    async () => {
      const st = await aiState(s);
      const anyStreaming = await s.page.$$eval(sel.ai, (els) => els.some((e) => e.dataset.streaming === 'true'));
      return st.n === n && !anyStreaming;
    },
    { timeout, what: `${n} finished answer(s)` },
  );
}

/** The chat id from the URL (`/c/<id>`), or null. */
export function chatIdOf(s) {
  const m = /^\/c\/([^/?#]+)/.exec(new URL(s.page.url()).pathname);
  return m ? m[1] : null;
}

/** Hover a message so its actions show, then click the action with `testid` inside it. */
export async function action(s, messageSel, index, testid) {
  const rows = await s.page.$$(messageSel);
  const row = index < 0 ? rows[rows.length + index] : rows[index];
  if (!row) throw new Error(`no ${messageSel} #${index}`);
  await row.hover();
  const btn = await row.$(`[data-testid="${testid}"]`);
  if (!btn) throw new Error(`no ${testid} on ${messageSel} #${index}`);
  await btn.click();
}

/** "2/3" of the sibling navigation in a message (or null). */
export async function siblingPos(s, messageSel, index) {
  const rows = await s.page.$$(messageSel);
  const row = index < 0 ? rows[rows.length + index] : rows[index];
  return row.$eval('[data-testid="sibling-position"]', (e) => e.textContent.trim()).catch(() => null);
}

/** A message tree for seeding (`POST /api/v1/chats/new`): `turns` question/answer pairs. */
export function makeHistory(turns, { answer = (i) => `Answer number ${i}.`, question = (i) => `Question number ${i}?`, model = 'mock', last = {} } = {}) {
  const messages = {};
  let parent = null;
  let current = null;
  const t0 = 1760000000;
  for (let i = 1; i <= turns; i++) {
    const u = randomUUID();
    const a = randomUUID();
    messages[u] = { id: u, parentId: parent, childrenIds: [a], role: 'user', content: question(i), timestamp: t0 + i * 2, models: [model] };
    messages[a] = { id: a, parentId: u, childrenIds: [], role: 'assistant', content: answer(i), model, done: true, timestamp: t0 + i * 2 + 1, ...(i === turns ? last : {}) };
    if (parent) messages[parent].childrenIds = [u];
    parent = a;
    current = a;
  }
  return { currentId: current, messages };
}

/** Create a chat through the API; returns its id. */
export async function seedChat(base, token, { title = 'Seeded chat', history, models = ['mock'] }) {
  const chat = await api(base, token, 'POST', '/api/v1/chats/new', { chat: { title, models, history, messages: [], tags: [], files: [], timestamp: Date.now() } });
  return chat.id;
}

/** Scroll metrics of the thread. */
export const scrollOf = (s) =>
  s.page.$eval('[data-testid="chat-thread"]', (e) => ({ top: e.scrollTop, height: e.scrollHeight, client: e.clientHeight, gap: e.scrollHeight - e.scrollTop - e.clientHeight }));

export { sleep, randomUUID };
