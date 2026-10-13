// Journey: build things in the Workspace and use them in a chat, through the real UI, as the seeded admin.
// Seeded through the API (not the steps under test): a knowledge base with one file, and the mock LLM's `mock-echo`
// model on the connection (`model_ids`). `mock-echo` answers with the request body it received, which is the only
// way the mock lets us see what reached the model (`owc mock-llm` logs nothing per request; `mock` answers with
// text derived from the last user message only).
//
//  1. Sign in; Workspace → Models from the sidebar → New model.
//  2. Fill name, base model `mock`, a system prompt, attach the knowledge base, function calling `legacy` (the
//     server then searches the model's knowledge before every answer; with the default, native mode, the model
//     would have to call a knowledge tool, which `mock` never does); save → the list shows it; the server stored
//     every value.
//  3. Reload the editor's deep link → the form shows the stored values.            [shots workspace-model-editor]
//  4. New chat: pick the model in the model picker, ask about the fact, send → the request names the model; the
//     reply row shows the model, the server stored the reply under its id, and the reply cites the attached
//     base's file (the sources panel shows the fact).                            [shots workspace-model-chat]
//  5. Reload the chat → the model and the sources are still there.
//  6. The system prompt reached the model: in the editor switch the base model to `mock-echo`, save, reload the
//     editor (base persisted), ask again in a new chat → the echoed upstream request has our system prompt as its
//     system message and the base's fact in its context.
//  7. Workspace → Prompts → New prompt: name (the command follows it), text with {{USER_NAME}}; save → listed; the
//     server stored it; reload the editor's deep link → the values are there.    [shots workspace-prompt-editor]
//  8. New chat: type `/` + the command → the list offers it                       [shots workspace-prompt-picker]
//     pick it → the composer holds the prompt's text (variable filled); send → the request's user message and the
//     message shown in the chat are the prompt's text; a reload keeps it.
// Every key screen: screenshots at 1440/768/390, axe, no sideways scroll.
//
//   node atrium/e2e/journeys/workspace.mjs http://127.0.0.1:21444
import { api, apiToken, axe, finish, launch, noSidewaysScroll, pathOf, shots, signIn, sleep, waitFor, waitPath, SIZES_3 } from '../lib.mjs';
import {
  INPUT,
  SHOTS,
  closeSources,
  count,
  expectText,
  expectToast,
  inputValue,
  lastSources,
  newChat,
  openSources,
  recordCompletions,
  replyDone,
  sendDraft,
  storedMessages,
  typeIn,
} from './lib/kw.mjs';

const base = process.argv[2];
const s = await launch(base, { tag: 'workspace-journey', out: SHOTS });
const { page } = s;
const MOCK = `http://127.0.0.1:${Number(new URL(base).port) + 1}/v1`;

const KB_NAME = 'Harbour handbook';
const FILE = 'tides.md';
const FACT = 'The Zephyr harbour gate closes at 21:40 on spring tides and is opened by the night pilot, Ines Varga.';
const MODEL = { id: 'harbour-guide', name: 'Harbour guide' };
const SYSTEM = 'You are the harbour office guide. Answer in one short paragraph and name the person on duty.';
const QUESTION = 'When does the Zephyr harbour gate close?';
const PROMPT = { name: 'Tide check', command: 'tide-check', content: 'Hello, this is {{USER_NAME}}. Please list the gate times for tomorrow.' };
const PROMPT_SENT = 'Hello, this is Admin. Please list the gate times for tomorrow.';

const completions = recordCompletions(s);
/** Pick `value` in the <select> whose <label> reads `label`. */
async function choose(label, value) {
  const handle = await page.evaluateHandle((text) => {
    const l = [...document.querySelectorAll('label')].find((x) => x.textContent.trim() === text);
    return l ? document.getElementById(l.htmlFor) : null;
  }, label);
  const el = handle.asElement();
  if (!el) throw new Error(`no control labelled "${label}"`);
  await el.select(value);
  await sleep(100);
}
const valueByLabel = (label) =>
  page.evaluate((text) => {
    const l = [...document.querySelectorAll('label')].find((x) => x.textContent.trim() === text);
    return l ? document.getElementById(l.htmlFor)?.value : null;
  }, label);
const val = (sel) => page.$eval(sel, (e) => e.value);
/** Click Save through the DOM (a toast in the corner may cover the button). */
const saveModel = () => page.$eval('[data-testid="workspace-models-save"]', (b) => b.click());
/** The model editor of MODEL, loaded from the server (a deep link). */
async function editorLoaded() {
  await page.waitForSelector('#workspace-models-name', { visible: true });
  await waitFor(async () => (await val('#workspace-models-name')) === MODEL.name, { what: 'the stored name in the form' });
  await waitFor(async () => !(await page.$('.ui-skeleton')), { what: 'the editor sections loaded' });
  await waitFor(async () => (await page.$eval('[data-testid="workspace-models-knowledge"]', (e) => e.innerText)).includes(KB_NAME), { what: 'the knowledge base shown' });
}
/** Open a new chat with MODEL picked in the model picker. */
async function newChatWithModel() {
  await newChat(s);
  await page.click('[data-testid="model-picker"]');
  await page.waitForSelector(`[data-testid="model-option"][data-model="${MODEL.id}"]`, { visible: true });
  await page.click(`[data-testid="model-option"][data-model="${MODEL.id}"]`);
  await waitFor(async () => (await count(s, '[data-testid="model-panel"]')) === 0, { what: 'the picker to close' });
  await waitFor(async () => (await page.$eval('[data-testid="model-picker"]', (b) => b.innerText)).includes(MODEL.name), { what: 'the model on the picker button' });
}
/** Ask QUESTION in the open new chat; returns the chat id and the completion body sent. */
async function ask() {
  await typeIn(s, QUESTION);
  completions.length = 0;
  await s.navigating(async () => {
    await sendDraft(s);
    await waitPath(s, /^\/c\/[0-9a-f-]{36}$/, 20000);
  });
  await waitFor(() => completions.length === 1, { what: 'the completion request' });
  await replyDone(s);
  return { chatId: pathOf(s).split('/')[2], body: completions[0] };
}
/** The `/` list open with the prompt's row (typed again after a phone-viewport reload). */
async function openSlash() {
  await page.waitForSelector(INPUT, { visible: true });
  if (!(await page.$('[data-testid="composer-suggest"]'))) {
    await page.click(INPUT);
    if (!(await inputValue(s)).startsWith('/tide')) await page.keyboard.type('/tide');
  }
  await page.focus(INPUT);
  await page.waitForSelector('[data-testid="composer-suggest"]', { visible: true });
  await waitFor(async () => (await page.$$eval('[data-testid="composer-suggest-row"]', (els) => els.map((e) => e.innerText).join('|'))).includes(`/${PROMPT.command}`), {
    what: `the /${PROMPT.command} row`,
  });
}

let token;
let kbId;
let modelChatId;
let promptId;
let err;
try {
  await s.step('seed: a knowledge base with a file, and mock-echo on the connection', async () => {
    token = await apiToken(base);
    await api(base, token, 'POST', '/openai/config/update', {
      ENABLE_OPENAI_API: true,
      OPENAI_API_BASE_URLS: [MOCK],
      OPENAI_API_KEYS: ['mock'],
      OPENAI_API_CONFIGS: { 0: { enable: true, model_ids: ['mock', 'mock-reasoner', 'mock-tools', 'mock-echo'] } },
    });
    const ids = (await api(base, token, 'GET', '/api/models')).data.map((m) => m.id);
    if (!ids.includes('mock') || !ids.includes('mock-echo')) throw new Error(`models ${ids}`);
    kbId = (await api(base, token, 'POST', '/api/v1/knowledge/create', { name: KB_NAME, description: 'Gate and tide rules' })).id;
    const form = new FormData();
    form.append('file', new Blob([`# Tides\n\n${FACT}\n`], { type: 'text/markdown' }), FILE);
    form.append('metadata', JSON.stringify({ knowledge_id: kbId }));
    const r = await fetch(`${base}/api/v1/files/`, { method: 'POST', headers: { Authorization: `Bearer ${token}` }, body: form });
    if (!r.ok) throw new Error(`upload: ${r.status} ${await r.text()}`);
    const fileId = (await r.json()).id;
    await waitFor(async () => (await api(base, token, 'GET', `/api/v1/knowledge/${kbId}/files`)).items.some((f) => f.id === fileId), { timeout: 30000, what: 'the file in the base' });
  });

  await s.step('sign in; Workspace → Models → New model', async () => {
    await signIn(s);
    await s.goto('/workspace', { waitFor: '[data-testid="sidebar"]' });
    await s.navigating(async () => {
      await page.click('a[href="/workspace/models"]');
      await waitPath(s, /^\/workspace\/models$/);
    });
    await page.waitForSelector('[data-testid="workspace-models-page"]', { visible: true });
    await page.click('[data-testid="workspace-models-new"]');
    await waitPath(s, /^\/workspace\/models\/new$/);
    await page.waitForSelector('#workspace-models-name', { visible: true });
  });

  await s.step('create the model: base mock, system prompt, knowledge, legacy function calling', async () => {
    await page.type('#workspace-models-name', MODEL.name);
    if ((await val('#workspace-models-id')) !== MODEL.id) throw new Error(`id ${await val('#workspace-models-id')}`);
    await choose('Base model', 'mock');
    await page.type('#workspace-models-system', SYSTEM);
    await choose('Attach a knowledge base', kbId);
    await waitFor(async () => (await page.$eval('[data-testid="workspace-models-knowledge"]', (e) => e.innerText)).includes(KB_NAME), { what: 'knowledge attached' });
    await page.type('#workspace-models-param-function_calling', 'legacy');
    await s.navigating(async () => {
      await saveModel();
      await waitPath(s, /^\/workspace\/models$/);
    });
    await expectToast(s, /Model created/);
    await page.waitForSelector(`[data-testid="workspace-models-row"][data-model-id="${MODEL.id}"]`, { visible: true });
    const m = await api(base, token, 'GET', `/api/v1/models/model?id=${MODEL.id}`);
    const k = m.meta?.knowledge || [];
    if (m.name !== MODEL.name || m.base_model_id !== 'mock') throw new Error(`stored name/base ${JSON.stringify(m)}`);
    if (m.params?.system !== SYSTEM || m.params?.function_calling !== 'legacy') throw new Error(`stored params ${JSON.stringify(m.params)}`);
    if (k.length !== 1 || k[0].id !== kbId || k[0].type !== 'collection') throw new Error(`stored knowledge ${JSON.stringify(k)}`);
  });

  await s.step("reload the editor's deep link: the values persisted", async () => {
    await s.goto(`/workspace/models/edit/${MODEL.id}`, { waitFor: '#workspace-models-name' });
    await editorLoaded();
    if ((await valueByLabel('Base model')) !== 'mock') throw new Error(`base ${await valueByLabel('Base model')}`);
    if ((await val('#workspace-models-system')) !== SYSTEM) throw new Error(`system ${await val('#workspace-models-system')}`);
    if ((await val('#workspace-models-param-function_calling')) !== 'legacy') throw new Error('function calling not shown');
    await s.idle();
    await shots(s, SHOTS, 'workspace-model-editor', { sizes: SIZES_3, prepare: editorLoaded });
    await axe(s, 'workspace-model-editor');
    await noSidewaysScroll(s, 'workspace-model-editor');
  });

  await s.step('use it in a chat: the reply is from the model and cites the attached base', async () => {
    await newChatWithModel();
    const { chatId, body } = await ask();
    modelChatId = chatId;
    if (body.model !== MODEL.id) throw new Error(`request model ${body.model}`);
    const label = await page.$eval('[data-testid="message-assistant"]:last-of-type [data-testid="message-model"]', (e) => e.innerText);
    if (!label.includes(MODEL.name)) throw new Error(`reply label ${label}`);
    await waitFor(async () => (await lastSources(s)).chips.includes(FILE), { what: `a ${FILE} source chip` });
    const panel = await openSources(s);
    if (!panel.includes('Ines Varga')) throw new Error(`panel ${panel}`);
    await axe(s, 'workspace-model-sources');
    await closeSources(s);
    const msgs = await storedMessages(api, base, token, chatId);
    const reply = msgs.find((m) => m.role === 'assistant');
    if (reply?.model !== MODEL.id || !reply.content) throw new Error(`stored reply ${JSON.stringify(reply)}`);
    await s.idle();
    await shots(s, SHOTS, 'workspace-model-chat', { sizes: SIZES_3, prepare: () => page.waitForSelector('[data-testid="mr-source-chip"]', { visible: true }) });
    await axe(s, 'workspace-model-chat');
    await noSidewaysScroll(s, 'workspace-model-chat');
  });

  await s.step('reload the chat: the model and the sources are still there', async () => {
    await s.goto(`/c/${modelChatId}`, { waitFor: '[data-testid="message-assistant"]' });
    await s.idle();
    await waitFor(async () => (await lastSources(s)).chips.includes(FILE), { what: 'the source chip after the reload' });
    const label = await page.$eval('[data-testid="message-assistant"]:last-of-type [data-testid="message-model"]', (e) => e.innerText);
    if (!label.includes(MODEL.name)) throw new Error(`reply label after reload ${label}`);
    await waitFor(async () => (await page.$eval('[data-testid="model-picker"]', (b) => b.innerText)).includes(MODEL.name), { what: 'the model on the picker after the reload' });
  });

  await s.step('the system prompt reaches the model (base switched to mock-echo in the editor)', async () => {
    await s.goto(`/workspace/models/edit/${MODEL.id}`, { waitFor: '#workspace-models-name' });
    await editorLoaded();
    await choose('Base model', 'mock-echo');
    await s.navigating(async () => {
      await saveModel();
      await waitPath(s, /^\/workspace\/models$/);
    });
    await expectToast(s, /saved|updated/i);
    await s.goto(`/workspace/models/edit/${MODEL.id}`, { waitFor: '#workspace-models-name' });
    await editorLoaded();
    if ((await valueByLabel('Base model')) !== 'mock-echo') throw new Error('the new base did not persist');
    await newChatWithModel();
    const { chatId } = await ask();
    const reply = (await storedMessages(api, base, token, chatId)).find((m) => m.role === 'assistant');
    const upstream = JSON.parse(reply.content);
    const system = upstream.messages.filter((m) => m.role === 'system').map((m) => (typeof m.content === 'string' ? m.content : JSON.stringify(m.content))).join('\n');
    if (!system.includes(SYSTEM)) throw new Error(`upstream system message: ${system}`);
    if (!JSON.stringify(upstream.messages).includes('Ines Varga')) throw new Error(`the base's fact is not in the upstream request: ${reply.content.slice(0, 400)}`);
    if (upstream.model !== 'mock-echo') throw new Error(`upstream model ${upstream.model}`);
    // The page shows that same echoed request.
    await waitFor(async () => (await page.$eval('[data-testid="message-assistant"]:last-of-type [data-testid="message-render"]', (e) => e.innerText)).includes(SYSTEM), {
      what: 'the echoed system prompt on the page',
    });
  });

  await s.step('Workspace → Prompts → New prompt: create it', async () => {
    await s.goto('/workspace', { waitFor: '[data-testid="sidebar"]' });
    await s.navigating(async () => {
      await page.click('a[href="/workspace/prompts"]');
      await waitPath(s, /^\/workspace\/prompts$/);
    });
    await page.waitForSelector('[data-testid="prompts-page"]', { visible: true });
    await page.click('[data-testid="prompts-new"]');
    await waitPath(s, /^\/workspace\/prompts\/new$/);
    await page.waitForSelector('#prompt-name', { visible: true });
    await page.type('#prompt-name', PROMPT.name);
    if ((await val('#prompt-command')) !== PROMPT.command) throw new Error(`command ${await val('#prompt-command')}`);
    await page.type('#prompt-content', PROMPT.content);
    await page.waitForSelector('[data-testid="prompt-variables"]', { visible: true });
    await s.navigating(async () => {
      await page.click('[data-testid="prompt-save"]');
      await waitPath(s, /^\/workspace\/prompts$/);
    });
    await expectToast(s, new RegExp(`Prompt /${PROMPT.command} created`));
    await waitFor(async () => (await page.$$eval('[data-testid="prompt-row"] .prompts-tools-command', (els) => els.map((e) => e.textContent))).includes(`/${PROMPT.command}`), { what: 'the new row' });
    const stored = (await api(base, token, 'GET', '/api/v1/prompts/')).find((p) => p.command === PROMPT.command);
    if (!stored || stored.name !== PROMPT.name || stored.content !== PROMPT.content) throw new Error(`stored ${JSON.stringify(stored)}`);
    promptId = stored.id;
  });

  await s.step("reload the prompt editor's deep link: the values persisted", async () => {
    const loaded = async () => {
      await page.waitForSelector('#prompt-name', { visible: true });
      await waitFor(async () => (await val('#prompt-name')) === PROMPT.name, { what: 'the stored name in the form' });
    };
    await s.goto(`/workspace/prompts/${promptId}`, { waitFor: '#prompt-name' });
    await loaded();
    if ((await val('#prompt-command')) !== PROMPT.command) throw new Error(`command ${await val('#prompt-command')}`);
    if ((await val('#prompt-content')) !== PROMPT.content) throw new Error(`content ${await val('#prompt-content')}`);
    await s.idle();
    await shots(s, SHOTS, 'workspace-prompt-editor', { sizes: SIZES_3, prepare: loaded });
    await axe(s, 'workspace-prompt-editor');
    await noSidewaysScroll(s, 'workspace-prompt-editor');
  });

  await s.step('a chat: / + the command offers the prompt; picking it fills the composer', async () => {
    await newChat(s);
    await typeIn(s, '/tide');
    await openSlash();
    await shots(s, SHOTS, 'workspace-prompt-picker', { sizes: SIZES_3, prepare: openSlash });
    await openSlash();
    await axe(s, 'workspace-prompt-picker');
    await page.keyboard.press('Enter');
    await waitFor(async () => (await inputValue(s)) === PROMPT_SENT, { what: 'the prompt text in the composer' });
    await waitFor(async () => (await count(s, '[data-testid="composer-suggest"]')) === 0, { what: 'the list to close' });
    await noSidewaysScroll(s, 'workspace-prompt-picker');
  });

  await s.step('send it: the sent message is the prompt; a reload keeps it', async () => {
    if ((await inputValue(s)) !== PROMPT_SENT) throw new Error(`draft after resizing: ${await inputValue(s)}`);
    await page.focus(INPUT);
    completions.length = 0;
    await s.navigating(async () => {
      await sendDraft(s);
      await waitPath(s, /^\/c\/[0-9a-f-]{36}$/, 20000);
    });
    await waitFor(() => completions.length === 1, { what: 'the completion request' });
    if (completions[0].user_message?.content !== PROMPT_SENT) throw new Error(`sent ${JSON.stringify(completions[0].user_message)}`);
    await replyDone(s);
    const chatId = pathOf(s).split('/')[2];
    const shown = await page.$eval('[data-testid="message-user"]', (e) => e.innerText);
    if (!shown.includes(PROMPT_SENT)) throw new Error(`shown ${shown}`);
    await s.goto(`/c/${chatId}`, { waitFor: '[data-testid="message-user"]' });
    await waitFor(async () => (await page.$eval('[data-testid="message-user"]', (e) => e.innerText)).includes(PROMPT_SENT), { what: 'the prompt text after a reload' });
    const q = (await storedMessages(api, base, token, chatId)).find((m) => m.role === 'user');
    if (q?.content !== PROMPT_SENT) throw new Error(`stored ${JSON.stringify(q)}`);
  });
} catch (e) {
  err = e;
}
await finish(s, err);
