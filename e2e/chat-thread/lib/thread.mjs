// Helpers shared by the chat e2e suites (chat-thread, message-render, composer). Not a test itself: e2e.sh only runs
// e2e/<suite>/*.mjs.
import http from 'node:http';
import path from 'node:path';
import { randomUUID } from 'node:crypto';
import { fileURLToPath } from 'node:url';
import { waitFor, sleep } from '../../lib.mjs';

const HERE = path.dirname(fileURLToPath(import.meta.url));
/** Screenshots of this task: reports/ar-chat/ (override with ATRIUM_SHOTS). */
export const SHOTS = process.env.ATRIUM_SHOTS || path.resolve(HERE, '../../../reports/ar-chat');
export const REPO = path.resolve(HERE, '../../..');

export const sel = {
  input: '#composer-input',
  user: '[data-testid="message-user"]',
  ai: '[data-testid="message-assistant"]',
  send: '[data-testid="composer-send"]',
  stop: '[data-testid="composer-stop"]',
  title: '[data-testid="chat-title"]',
};

/** Type a message and send it (Enter on a desktop; the send button on a touch screen, where Enter adds a line). */
export async function send(s, text, page = s.page) {
  // A screenshot at the phone size reloads the page: let it finish booting before typing.
  if (page === s.page) await s.idle(300);
  await page.waitForSelector(`${sel.input}:not([disabled])`, { visible: true });
  await page.click(sel.input);
  await page.type(sel.input, text);
  if (await page.evaluate(() => matchMedia('(pointer: coarse)').matches)) {
    await page.waitForSelector(`${sel.send}:not([disabled])`, { visible: true });
    await page.click(sel.send);
  } else {
    await page.keyboard.press('Enter');
  }
}

/** Every reply on screen: id, status (`data-status`), being written, its rendered text, the model label. */
export const replies = (page) =>
  page.$$eval(sel.ai, (els) =>
    els.map((e) => ({
      id: e.dataset.messageId,
      status: e.dataset.status,
      streaming: e.dataset.streaming === 'true' || e.getAttribute('aria-busy') === 'true',
      text: (e.querySelector('[data-testid="message-render"]')?.innerText || '').trim(),
      model: e.querySelector('[data-testid="message-model"]')?.textContent.trim() || '',
    })),
  );

/** Texts of the questions on screen. */
export const questions = (page) => page.$$eval('[data-testid="message-user-text"]', (els) => els.map((e) => e.textContent.trim()));

/** Wait until there are `n` replies and none is being written (and Send is back). */
export async function waitReplies(s, n, { timeout = 30000, page = s.page } = {}) {
  try {
    await waitFor(
      async () => {
        const r = await replies(page);
        return r.length === n && r.every((x) => !x.streaming && x.status !== 'streaming' && x.status !== 'pending');
      },
      { timeout, what: `${n} finished repl${n === 1 ? 'y' : 'ies'}` },
    );
  } catch (err) {
    const r = await replies(page).catch(() => []);
    throw new Error(`${err.message}; on screen: ${JSON.stringify(r.map((x) => ({ id: x.id?.slice(-6), status: x.status, streaming: x.streaming })))}`);
  }
  await page.waitForSelector(sel.send, { visible: true, timeout });
}

/** Words in a text. */
export const words = (t) => (t.trim() ? t.trim().split(/\s+/).length : 0);

/** Wait until reply `index` (negative: from the end) shows at least `n` words; returns its text. */
export const waitWords = (s, index, n, timeout = 20000, page = s.page) =>
  waitFor(
    async () => {
      const r = await replies(page);
      const x = r[index < 0 ? r.length + index : index];
      return x && words(x.text) >= n ? x.text : null;
    },
    { timeout, interval: 50, what: `${n} words in reply ${index}` },
  );

/** The chat id from the URL (`/c/<id>`), or null. */
export function chatIdOf(page) {
  const m = /^\/c\/([^/?#]+)/.exec(new URL(page.url()).pathname);
  return m ? m[1] : null;
}

/** Hover a message so its actions show, then click the action with `testid` inside it. */
export async function action(s, messageSel, index, testid, page = s.page) {
  const rows = await page.$$(messageSel);
  const row = index < 0 ? rows[rows.length + index] : rows[index];
  if (!row) throw new Error(`no ${messageSel} #${index}`);
  await row.hover();
  const btn = await row.$(`[data-testid="${testid}"]`);
  if (!btn) throw new Error(`no ${testid} on ${messageSel} #${index}`);
  await btn.click();
}

/** Whether a message row has the action `testid`. */
export async function hasAction(s, messageSel, index, testid) {
  const rows = await s.page.$$(messageSel);
  const row = index < 0 ? rows[rows.length + index] : rows[index];
  return !!(row && (await row.$(`[data-testid="${testid}"]`)));
}

/** "2/3" of a message's version arrows (or null). */
export async function siblingPos(s, messageSel, index, page = s.page) {
  const rows = await page.$$(messageSel);
  const row = index < 0 ? rows[rows.length + index] : rows[index];
  if (!row) return null;
  return row.$eval('[data-testid="sibling-position"]', (e) => e.textContent.trim()).catch(() => null);
}

/** Scroll metrics of the thread. */
export const scrollOf = (page) =>
  page.$eval('[data-testid="chat-thread"]', (e) => ({ top: e.scrollTop, height: e.scrollHeight, client: e.clientHeight, gap: e.scrollHeight - e.scrollTop - e.clientHeight }));

/** A reply message for [importChat]: `{ content, parts, citations, statusSteps, usage, ... }` over these defaults. */
export function reply(fields = {}) {
  return { role: 'assistant', model: 'mock', modelName: 'mock', status: 'completed', finishReason: 'stop', ...fields };
}

/**
 * Create a chat of `as` through `POST /chats/import` (`atrium.chats.v1`): `turns` is a list of `[question, reply]`
 * pairs (a reply is a string or a [reply] object). Returns the new chat id. Messages get times one second apart.
 */
export async function importChat(seed, as, { title = 'Imported chat', turns, tags = [], models = ['mock'], pinned = false } = {}) {
  const t0 = Date.parse('2026-10-01T09:00:00Z');
  const messages = [];
  let parent = null;
  let t = 0;
  for (const [q, a] of turns) {
    const u = { id: randomUUID(), parentId: parent, role: 'user', content: q, createdAt: new Date(t0 + 1000 * t++).toISOString() };
    const r = typeof a === 'string' ? reply({ content: a, parts: [{ type: 'text', text: a }] }) : reply(a);
    const m = { id: randomUUID(), parentId: u.id, createdAt: new Date(t0 + 1000 * t++).toISOString(), content: '', parts: [], ...r };
    messages.push(u, m);
    parent = m.id;
  }
  const now = new Date(t0 + 1000 * t).toISOString();
  const record = {
    format: 'atrium.chats.v1',
    exportedAt: now,
    chat: { id: randomUUID(), title, pinned, archived: false, archivedAt: null, projectPath: [], tags, models, activeLeafId: parent, createdAt: new Date(t0).toISOString(), updatedAt: now },
    messages,
  };
  const res = await seed.call('POST', '/api/v1/chats/import', record, as);
  if (!res.created?.length) throw new Error(`import failed: ${JSON.stringify(res)}`);
  return res.created[0].chatId;
}

/**
 * A tiny OpenAPI tool server on 127.0.0.1:`port` (one operation, `POST /stamp`, which echoes its body), registered by
 * the admin as a local tool server, and a custom model "Stamper" on `mock-tools` that has only this server's tools (so
 * the mock calls it). `confirm`: the server asks before every call (`confirmTools: all`).
 */
export async function stampOffice(seed, { port, confirm = true, modelId = 'stamper', name = 'Stamp office' } = {}) {
  const calls = [];
  const server = http.createServer((req, res) => {
    let body = '';
    req.on('data', (c) => (body += c));
    req.on('end', () => {
      calls.push(body);
      const out = JSON.stringify({ stamped: true, echo: body });
      res.writeHead(200, { 'content-type': 'application/json', 'content-length': Buffer.byteLength(out) });
      res.end(out);
    });
  });
  await new Promise((resolve) => server.listen(port, '127.0.0.1', resolve));
  const spec = {
    openapi: '3.0.0',
    info: { title: 'Stamp', version: '1' },
    paths: {
      '/stamp': {
        post: {
          operationId: 'stamp_document',
          summary: 'Stamp a document',
          requestBody: { content: { 'application/json': { schema: { type: 'object', properties: { text: { type: 'string' } }, required: ['text'] } } } },
          responses: { 200: { description: 'ok' } },
        },
      },
    },
  };
  const ts = await seed.call('POST', '/api/v1/tool-servers', {
    name,
    kind: 'openapi',
    config: { baseUrl: `http://127.0.0.1:${port}`, local: true, openapi: { inlineSpec: JSON.stringify(spec) }, confirmTools: { mode: confirm ? 'all' : 'none' } },
    access: { everyone: 'read', grants: [] },
  });
  const model = await seed.call('POST', '/api/v1/models', {
    id: modelId,
    kind: 'custom',
    name: modelId === 'stamper' ? 'Stamper' : modelId,
    baseModelId: 'mock-tools',
    builtinTools: [],
    toolServerIds: [ts.id],
    access: { everyone: 'read', grants: [] },
  });
  return { server, toolServer: ts, model, calls, close: () => new Promise((r) => server.close(r)) };
}

export { randomUUID, sleep };
