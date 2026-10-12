// message-render: replies streamed live over socket.io from the real backend.
//
// - `mock-reasoner` (owc mock-llm): a thinking block that runs, then collapses with its duration; the streaming caret.
// - `script` (the pipeline-tools fake from harness/fakes, started here on <port>+2): a scripted model that streams any
//   text and tool calls. Through two workspace models it gives a live builtin tool call (native function calling) and
//   a knowledge-base answer with retrieval statuses, sources and an inline [1] marker (legacy function calling).
//
//   node atrium/e2e/message-render/live.mjs http://127.0.0.1:21220
import { spawn } from 'node:child_process';
import fs from 'node:fs';
import { launch, signIn, shots, axe, noSidewaysScroll, finish, apiToken, api, waitFor, clickText, waitPath, sleep } from '../lib.mjs';

const BASE = process.argv[2];
const SHOTS = process.env.ATRIUM_SHOTS || new URL('../../../reports/atrium-message-render', import.meta.url).pathname;
const FAKE_PORT = Number(new URL(BASE).port) + 2;
const FAKE = `http://127.0.0.1:${FAKE_PORT}`;
const MOCK = `http://127.0.0.1:${Number(new URL(BASE).port) + 1}/v1`;

fs.mkdirSync(SHOTS, { recursive: true });
const fake = spawn(process.execPath, [new URL('../../../harness/fakes/pipeline-tools/server.mjs', import.meta.url).pathname, String(FAKE_PORT)], {
  stdio: 'ignore',
});
const s = await launch(BASE, { tag: 'message-render-live', out: SHOTS });
const { page } = s;

const last = '[data-testid="message-assistant"]:last-of-type [data-testid="message-render"]';

async function newChatWith(modelName) {
  // A page load rather than the "New chat" entry: the foundation's default chat view can bounce back to the open chat.
  await s.goto('/', { waitFor: '#composer-input' });
  await waitFor(() => page.$eval('[data-testid="socket-status"]', (e) => e.dataset.state === 'ok'), { what: 'socket connected' });
  await page.click('[data-testid="model-picker"]');
  // The composer's searchable picker (options) or the thread's plain menu (menu items), whichever the page has.
  await clickText(s, '[data-testid="model-panel"] [role="option"], [role="menuitemradio"]', new RegExp(`^${modelName}`));
  await waitFor(() => page.$eval('[data-testid="model-picker"]', (e, name) => e.textContent.includes(name), modelName), { what: `model ${modelName}` });
}

async function send(text) {
  await page.click('#composer-input');
  // Set the draft in one go (typing a long script key by key is slow), then press Enter like a user.
  await page.$eval(
    '#composer-input',
    (el, v) => {
      const setter = Object.getOwnPropertyDescriptor(HTMLTextAreaElement.prototype, 'value').set;
      setter.call(el, v);
      el.dispatchEvent(new Event('input', { bubbles: true }));
    },
    text,
  );
  await page.keyboard.press('Enter');
  await page.waitForSelector('[data-testid="message-assistant"]', { visible: true });
}

const settled = () =>
  waitFor(
    async () =>
      !(await page.$('[data-testid="composer-stop"]')) &&
      (await page.$eval(last, (e) => !e.querySelector('.message-render-caret') && !e.querySelector('[data-state="running"]')).catch(() => false)),
    { timeout: 30000, what: 'reply finished' },
  );

let err;
try {
  await s.step('fake model up; connection, tools model, knowledge base and KB model seeded through the API', async () => {
    await waitFor(() => fetch(`${FAKE}/health`).then((r) => r.ok).catch(() => false), { what: 'pipeline-tools fake' });
    const token = await apiToken(BASE);
    await api(BASE, token, 'POST', '/openai/config/update', {
      ENABLE_OPENAI_API: true,
      OPENAI_API_BASE_URLS: [MOCK, `${FAKE}/v1`],
      OPENAI_API_KEYS: ['mock', 'fk'],
      OPENAI_API_CONFIGS: {},
    });
    await api(BASE, token, 'GET', '/api/models');
    await api(BASE, token, 'POST', '/api/v1/models/create', {
      id: 'script-tools',
      name: 'Script tools',
      base_model_id: 'script',
      meta: { description: 'Scripted model with builtin tools' },
      params: {},
    });
    await api(BASE, token, 'POST', '/api/v1/retrieval/embedding/update', {
      RAG_EMBEDDING_ENGINE: 'openai',
      RAG_EMBEDDING_MODEL: 'mock-embed',
      RAG_EMBEDDING_BATCH_SIZE: 4,
      openai_config: { url: MOCK, key: 'k' },
    });
    const form = new FormData();
    const text = '# Radiation\n\nAlpha particles are helium nuclei. They are stopped by paper.\n\n## Beta\n\nBeta particles are electrons.\n';
    form.append('file', new Blob([text], { type: 'text/markdown' }), 'radiation.md');
    const up = await fetch(`${BASE}/api/v1/files/`, { method: 'POST', headers: { Authorization: `Bearer ${token}` }, body: form });
    if (!up.ok) throw new Error(`upload ${up.status} ${await up.text()}`);
    const file = await up.json();
    await waitFor(
      async () => {
        const st = await api(BASE, token, 'GET', `/api/v1/files/${file.id}/process/status`).catch(() => null);
        return !st || st.status === 'completed' || st.status === undefined;
      },
      { timeout: 20000, what: 'file processed' },
    );
    const kb = await api(BASE, token, 'POST', '/api/v1/knowledge/create', { name: 'Physics', description: 'Radiation notes' });
    await api(BASE, token, 'POST', `/api/v1/knowledge/${kb.id}/file/add`, { file_id: file.id });
    await api(BASE, token, 'POST', '/api/v1/models/create', {
      id: 'script-kb',
      name: 'Script KB',
      base_model_id: 'script',
      meta: { description: 'Scripted model with a knowledge base', knowledge: [{ id: kb.id, type: 'collection', name: 'Physics' }] },
      params: { function_calling: 'legacy' },
    });
  });

  await s.step('sign in', () => signIn(s));

  await s.step('mock-reasoner: thinking runs live, then collapses with its duration; the caret follows the text', async () => {
    await newChatWith('mock-reasoner');
    await send('Explain radioactive decay');
    await waitFor(() => page.$(`${last} [data-testid="mr-reasoning"][data-state="running"]`), { what: 'thinking block running' });
    const running = await page.$eval(`${last} [data-testid="mr-reasoning"] button`, (b) => [b.textContent, b.getAttribute('aria-expanded')].join('|'));
    if (running !== 'Thinking…|false') throw new Error(`while thinking: ${running}`);
    await page.click(`${last} [data-testid="mr-reasoning"] button`);
    await waitFor(() => page.$eval(`${last} [data-testid="mr-reasoning"] .message-render-block-body`, (e) => e.textContent.trim().length > 0), { what: 'live thoughts' });
    await waitFor(() => page.$(`${last} > .message-render-md .message-render-caret`), { what: 'caret in the answer' });
    await page.screenshot({ path: `${SHOTS}/streaming-1440.png` });
    await settled();
    const done = await page.$eval(`${last} [data-testid="mr-reasoning"]`, (e) => [e.dataset.state, e.querySelector('button').textContent].join('|'));
    if (!/^done\|Thought for (under a second|\d+ seconds?)$/.test(done)) throw new Error(`after thinking: ${done}`);
    const answer = await page.$eval(`${last} > .message-render-md`, (e) => e.textContent.trim());
    if (answer.length < 20) throw new Error(`answer: ${answer}`);
    await waitPath(s, /^\/c\/[\w-]+$/);
    await s.idle();
    await shots(s, SHOTS, 'live-reasoning');
    await axe(s, 'live-reasoning');
  });

  await s.step('reloaded from the server, the reply renders the same way', async () => {
    const before = await page.$eval(`${last} > .message-render-md`, (e) => e.textContent.trim());
    await s.goto(new URL(page.url()).pathname, { waitFor: `${last} [data-testid="mr-reasoning"]` });
    await s.idle();
    const r = await page.$eval(last, (e) => ({
      head: e.querySelector('[data-testid="mr-reasoning"] button').textContent,
      text: e.querySelector(':scope > .message-render-md').textContent.trim(),
      caret: !!e.querySelector('.message-render-caret'),
    }));
    if (!/^Thought for/.test(r.head) || r.caret || r.text !== before) throw new Error(`after reload ${JSON.stringify(r)} vs ${before}`);
  });

  const FINAL = [
    '## Timestamp report',
    '',
    'The tool answered, so here is a snippet:',
    '',
    '```kotlin',
    'fun main() = println("decay")',
    '```',
    '',
    '| step | result |',
    '|---|---|',
    '| tool | ok |',
    '',
    'And a formula: $N(t) = N_0 e^{-\\lambda t}$.',
  ].join('\n');

  await s.step('a live tool call, then a streamed markdown answer (code, table, math)', async () => {
    await newChatWith('Script tools');
    const script = { rounds: [[{ id: 'call_ts1', name: 'get_current_timestamp', arguments: {} }]], final: FINAL };
    await send(`SCRIPT ${JSON.stringify(script)}`);
    await waitFor(() => page.$(`${last} [data-testid="mr-tool"]`), { what: 'tool block' });
    await settled();
    const tool = await page.$eval(`${last} [data-testid="mr-tool"]`, (e) => [e.dataset.state, e.querySelector('button').textContent].join('|'));
    if (tool !== 'done|Used get_current_timestamp') throw new Error(`tool ${tool}`);
    await page.click(`${last} [data-testid="mr-tool"] button`);
    const result = await page.$$eval(`${last} [data-testid="mr-tool"] pre code`, (l) => l.map((c) => c.textContent));
    if (result.length !== 2 || !/\d{4}/.test(result[1])) throw new Error(`tool io ${JSON.stringify(result)}`);
    await waitFor(() => page.$(`${last} > .message-render-md [data-testid="mr-code"] .hljs-keyword`), { what: 'highlighted kotlin' });
    await waitFor(() => page.$(`${last} > .message-render-md .katex`), { what: 'KaTeX' });
    const r = await page.$eval(`${last} > .message-render-md`, (e) => ({
      h2: e.querySelector('h2')?.textContent,
      table: e.querySelectorAll('.message-render-table td').length,
      lang: e.querySelector('.message-render-code-lang')?.textContent,
    }));
    if (r.h2 !== 'Timestamp report' || r.table !== 2 || r.lang !== 'kotlin') throw new Error(`answer ${JSON.stringify(r)}`);
    await s.idle();
    await shots(s, SHOTS, 'live-tools');
    await axe(s, 'live-tools');
    await noSidewaysScroll(s, 'live-tools');
  });

  await s.step('a knowledge-base answer: retrieval statuses, a source chip and a live [1] marker', async () => {
    await newChatWith('Script KB');
    await send(`What stops alpha particles? SCRIPT ${JSON.stringify({ final: 'Alpha particles are stopped by **paper** [1].' })}`);
    await settled();
    await waitFor(() => page.$(`${last} [data-testid="mr-source-chip"]`), { what: 'source chip' });
    const r = await page.$eval(last, (e) => ({
      status: e.querySelector('[data-testid="mr-status"]')?.textContent,
      chips: [...e.querySelectorAll('[data-testid="mr-source-chip"] .truncate')].map((c) => c.textContent),
      cites: e.querySelectorAll('[data-testid="mr-cite"]').length,
    }));
    if (!/^Found \d+ sources?$/.test(r.status || '')) throw new Error(`status ${r.status}`);
    if (r.chips[0] !== 'radiation.md' || r.cites !== 1) throw new Error(`sources ${JSON.stringify(r)}`);
    await page.click(`${last} [data-testid="mr-status"] button`);
    const steps = await page.$$eval(`${last} .message-render-status-list > li`, (l) => l.map((x) => x.textContent));
    if (!steps.some((t) => /^Searching knowledge for “What stops alpha particles\?/.test(t))) throw new Error(`steps ${steps}`);
    await page.click(`${last} [data-testid="mr-cite"]`);
    await page.waitForSelector('[data-testid="mr-sources-panel"]', { visible: true });
    const passage = await page.$$eval('[data-testid="mr-source"] .message-render-passage-text', (l) => l.map((p) => p.textContent).join(' | '));
    if (!/stopped by paper/.test(passage)) throw new Error(`passage ${passage}`);
    await sleep(400); // let the sheet finish sliding in before checking contrast
    await axe(s, 'live-sources-panel');
    await page.keyboard.press('Escape');
    await waitFor(async () => !(await page.$('[data-testid="mr-sources-panel"]')), { what: 'panel closed' });
    await s.idle();
    await shots(s, SHOTS, 'live-knowledge');
    await axe(s, 'live-knowledge');
  });

  await sleep(100);
} catch (e) {
  err = e;
}
fake.kill();
await finish(s, err);
