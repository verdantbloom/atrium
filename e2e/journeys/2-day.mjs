// Journey 2, a user's day: Ann works through one day in Atrium; Bob reads and continues what she shared.
//
//  1. A chat with an attached file: the answer cites the file (chip and sources panel with the passage).
//  2. "Search the web" on: the model searches (a SearXNG-like service on a local port) and the reply shows it.
//  3. A knowledge base question (# picks the base): the answer cites the base's file.
//  4. Ann turns on the note tool in the composer: the run waits for Allow, then the note exists in Notes.
//  5. A model that writes Python ("Run code" on): Atrium asks first, then runs it in the browser sandbox.
//  6. Read a reply aloud (the built-in voice, real model files) and dictate the next question (a fake speech-to-text
//     service on <port>+2, a humming microphone).
//  7. Share the first chat with Bob; Bob, in his own browser, opens the link and continues the chat in his own copy.
// Screens along the way: 1440 and 390 shots, axe, no sideways scrolling. Needs a copy of Pyodide (scripts/pyodide.sh
// fetch) and the Kokoro files (2-day.env).
import { execFileSync } from 'node:child_process';
import fs from 'node:fs';
import http from 'node:http';
import path from 'node:path';
import { axe, finish, launch, noSidewaysScroll, seeder, shots, signIn, sleep, waitFor } from '../lib.mjs';
import { useMockEmbeddings, seedFile, waitReady } from '../knowledge/helpers.js';
import { fakeMicrophone, startFakeStt, TRANSCRIPT } from '../memories-voice/fake-stt.js';
import { readState } from '../memories-voice/helpers.js';
import { REPO, SHOTS, expectText, person, press } from './lib/journey.js';

const base = process.argv[2];
const PORT = Number(new URL(base).port);
const stt = await startFakeStt(PORT + 2);
// A search service answering like SearXNG's JSON API. Its results point at this machine, so the server's page
// loader refuses them (no request leaves the machine); the search step and its links still show.
const queries = [];
const searx = http.createServer((req, res) => {
  const u = new URL(req.url, 'http://x');
  queries.push(u.searchParams.get('q'));
  const at = `http://127.0.0.1:${searx.address().port}`;
  res.writeHead(200, { 'Content-Type': 'application/json' });
  res.end(
    JSON.stringify({
      query: u.searchParams.get('q'),
      results: [
        { url: `${at}/tides`, title: 'Gull Point tide table', content: 'High water at Gull Point is at 06:12 and 18:40.' },
        { url: `${at}/keepers`, title: 'Lighthouse keepers of the coast', content: 'Keepers kept logs of every storm.' },
      ],
    }),
  );
});
await new Promise((r) => searx.listen(0, '127.0.0.1', r));

const s = await launch(base, { tag: 'journey:day', out: SHOTS });
const { page } = s;
await page.evaluateOnNewDocument(fakeMicrophone);
// "Stop" cuts off speech that is still streaming.
s.expectAbort(/^\/api\/v1\/audio\/speech$/, 'POST');

const FACT = "The keeper's cat at Gull Point lighthouse is called Biscuit Thunder.";
const LAMP = 'The Gull Point lamp was replaced with an LED lantern in 2019 and is visible for 18 nautical miles.';
const sel = { ai: '[data-testid="message-assistant"]', input: '#composer-input' };
const replies = () => page.$$eval(sel.ai, (els) => els.map((e) => ({ status: e.dataset.status, text: e.innerText })));
async function waitReplies(n, timeout = 60000, p = page) {
  await waitFor(
    async () => {
      const r = await p.$$eval(sel.ai, (els) => els.map((e) => e.dataset.status));
      return r.length >= n && r.slice(0, n).every((x) => x && x !== 'streaming' && x !== 'pending') ? r : null;
    },
    { what: `${n} finished replies`, timeout },
  );
}
async function send(text, p = page) {
  await p.waitForSelector(sel.input, { visible: true });
  await p.focus(sel.input);
  await p.keyboard.type(text);
  await p.keyboard.press('Enter');
}
async function newChat(query = '') {
  await s.goto(`/${query}`, { waitFor: sel.input });
  await s.idle(300);
}
const chatId = () => new URL(page.url()).pathname.split('/')[2];

try {
  const dist = process.env.ATRIUM_DIST || path.join(REPO, 'build/dist/js/productionExecutable');
  if (!fs.existsSync(path.join(REPO, '.tools/pyodide/current/pyodide.mjs'))) throw new Error('no Pyodide copy: run scripts/pyodide.sh fetch');
  execFileSync(path.join(REPO, 'scripts/pyodide.sh'), ['link', dist], { stdio: 'ignore' });

  const seed = await seeder(s.BASE);
  await seed.shareModels(['mock', 'mock-tools']);
  await useMockEmbeddings(seed);
  await seed.settings('web-search', { enabled: true, engine: 'searxng', providers: { searxng: { queryUrl: `http://127.0.0.1:${searx.address().port}/search` } } });
  await seed.settings('code', { execution: { enabled: true }, interpreter: { enabled: true } });
  await seed.settings('audio', { stt: { engine: 'openai', model: 'whisper-1', openai: { baseUrl: stt.url, apiKey: 'fake-stt-key' } } });
  const everyone = { everyone: 'read', grants: [] };
  await seed.call('POST', '/api/v1/models', { id: 'pycoder', kind: 'custom', name: 'Py Coder', baseModelId: 'mock-tools', builtinTools: [], access: everyone });
  const ANN = await seed.user({ name: 'Ann Archer' });
  const BOB = await seed.user({ name: 'Bob Baker' });
  for (const u of [ANN, BOB]) await seed.call('PATCH', '/api/v1/me/settings', { memoriesEnabled: false }, u);
  // The team's handbook, kept by the admin and readable by everyone.
  const kb = await seed.call('POST', '/api/v1/knowledge-bases', { name: 'Lighthouse handbook', description: 'How Gull Point works', access: everyone });
  await seedFile(seed, kb.id, 'lamp.md', `# The lamp\n\n${LAMP}\n`);
  await waitReady(seed, kb.id);

  await s.step('Ann signs in to a new chat', async () => {
    await signIn(s, ANN);
    await page.waitForSelector(sel.input, { visible: true });
    await shots(s, SHOTS, 'day-new-chat', { prepare: () => page.waitForSelector(sel.input, { visible: true }) });
    await axe(s, 'new chat');
    await noSidewaysScroll(s, 'new chat');
  });

  let firstChat;
  await s.step('a question about an attached file: the answer cites it', async () => {
    await newChat();
    const input = await page.waitForSelector('[data-testid="composer-file-input"]');
    const file = path.join(fs.mkdtempSync('/tmp/atrium-day-'), 'keeper.txt');
    fs.writeFileSync(file, `${FACT}\nShe sleeps on the lamp room stairs.\n`);
    await input.uploadFile(file);
    await waitFor(async () => (await page.$$eval('[data-testid="composer-file"]', (els) => els.map((e) => e.innerText).join('|'))).includes('keeper.txt'), { what: 'attached' });
    await waitFor(() => page.$eval('[data-testid="composer-send"]', (b) => !b.disabled), { what: 'ready to send', timeout: 30000 });
    await send("What is the keeper's cat called?");
    await waitFor(() => /^\/c\//.test(new URL(page.url()).pathname), { what: 'the chat has its URL' });
    firstChat = chatId();
    await waitReplies(1);
    await page.waitForSelector(`${sel.ai} [data-testid="mr-source-chip"]`, { visible: true, timeout: 20000 });
    const chips = await page.$$eval(`${sel.ai} [data-testid="mr-source-chip"]`, (l) => l.map((b) => b.textContent));
    if (!chips.some((c) => /keeper\.txt/.test(c))) throw new Error(`sources ${chips}`);
    await press(page, `${sel.ai} [data-testid="mr-source-chip"]`);
    await page.waitForSelector('[data-testid="mr-sources-panel"]', { visible: true });
    await expectText(page, /Biscuit Thunder/);
    await shots(s, SHOTS, 'day-sources');
    await axe(s, 'sources');
    await page.keyboard.press('Escape');
  });

  await s.step('"Search the web" on: the model searches and the reply lists what it found', async () => {
    // A model that calls the tools it is offered: with web search on, it searches.
    await newChat('?model=mock-tools');
    await press(page, '[data-testid="composer-chip-WebSearch"]');
    await waitFor(() => page.$eval('[data-testid="composer-chip-WebSearch"]', (e) => e.getAttribute('aria-pressed') === 'true'), { what: 'web search on' });
    await send('When is high water at Gull Point today?');
    await waitReplies(1);
    await waitFor(() => queries.length > 0, { what: 'the search service was asked' });
    await page.waitForSelector(`${sel.ai} [data-testid="mr-tool"], ${sel.ai} [data-testid="mr-status"]`, { visible: true });
    const shown = await page.$eval(sel.ai, (e) => e.innerText);
    if (!/search/i.test(shown)) throw new Error(`the reply does not show the search: ${shown}`);
    await shots(s, SHOTS, 'day-web-search');
  });

  await s.step('a knowledge base question: # picks the base, the answer cites its file', async () => {
    await newChat();
    await page.focus(sel.input);
    await page.keyboard.type('#Lighth');
    await page.waitForSelector('[data-testid="composer-suggest"]', { visible: true });
    await waitFor(() => page.$eval('[data-testid="composer-suggest"]', (e) => /Lighthouse handbook/.test(e.innerText)), { what: 'the base offered' });
    await page.keyboard.press('Enter');
    await waitFor(async () => (await page.$$eval('[data-testid="composer-file"]', (els) => els.map((e) => e.innerText).join('|'))).includes('Lighthouse handbook'), { what: 'base attached' });
    await page.keyboard.type('When was the lamp replaced?');
    await page.keyboard.press('Enter');
    await waitReplies(1);
    await page.waitForSelector(`${sel.ai} [data-testid="mr-source-chip"]`, { visible: true, timeout: 20000 });
    const chips = await page.$$eval(`${sel.ai} [data-testid="mr-source-chip"]`, (l) => l.map((b) => b.textContent));
    if (!chips.some((c) => /lamp\.md/.test(c))) throw new Error(`sources ${chips}`);
    await press(page, `${sel.ai} [data-testid="mr-source-chip"]`);
    await expectText(page, /LED lantern/);
    await page.keyboard.press('Escape');
    await shots(s, SHOTS, 'day-knowledge');
  });

  await s.step('a tool that changes data waits for Allow; the note is there afterwards', async () => {
    await newChat('?model=mock-tools');
    await press(page, '[data-testid="composer-chip-tools"]');
    const tool = '[data-testid="composer-tool"][data-tool="builtin:note_create"] [role="switch"]';
    await page.waitForSelector(tool, { visible: true });
    await press(page, tool);
    await waitFor(() => page.$eval(tool, (e) => e.getAttribute('aria-checked') === 'true'), { what: 'the note tool on' });
    await page.keyboard.press('Escape');
    await waitFor(async () => (await page.$eval('[data-testid="composer-chip-tools"]', (e) => e.innerText)).includes('1'), { what: 'Tools · 1' });
    await send('Make a note of the tide times');
    await page.waitForSelector('[data-testid="tool-confirmation"] [data-testid="tool-allow"]', { visible: true, timeout: 30000 });
    await axe(s, 'tool confirmation');
    await page.screenshot({ path: path.join(SHOTS, 'day-tool-confirmation-1440.png') });
    await press(page, '[data-testid="tool-confirmation"] [data-testid="tool-allow"]');
    await waitReplies(1);
    const notes = (await seed.call('GET', '/api/v1/notes?limit=50', undefined, ANN)).items;
    if (notes.length !== 1) throw new Error(`${notes.length} notes`);
    await s.goto('/notes', { waitFor: '[data-testid="sidebar"]' });
    await expectText(page, new RegExp(notes[0].title.replace(/[.*+?^${}()|[\]\\]/g, '\\$&')));
  });

  await s.step('the model writes Python: Atrium asks, then runs it in the browser sandbox', async () => {
    await newChat('?model=pycoder');
    await page.waitForSelector('[data-testid="composer-chip-CodeInterpreter"]', { visible: true });
    await press(page, '[data-testid="composer-chip-CodeInterpreter"]');
    await waitFor(() => page.$eval('[data-testid="composer-chip-CodeInterpreter"]', (e) => e.getAttribute('aria-pressed') === 'true'), { what: 'Run code on' });
    await send('Work out the tide difference');
    await page.waitForSelector('[data-testid="code-confirmation"]', { visible: true, timeout: 30000 });
    await page.screenshot({ path: path.join(SHOTS, 'day-code-confirmation-1440.png') });
    await press(page, '[data-testid="code-run"]');
    await page.waitForSelector('[data-testid="mr-run"]', { visible: true, timeout: 30000 });
    await waitReplies(1, 90000);
    await waitFor(async () => ['failed', 'succeeded'].includes(await page.$eval('[data-testid="mr-run"]', (e) => e.dataset.state)), { what: 'the code ran' });
    if (!/in your browser/.test(await page.$eval('[data-testid="mr-run"]', (e) => e.innerText))) throw new Error('not run in the browser');
    const frames = await page.$$eval('iframe', (els) => els.map((e) => e.getAttribute('sandbox')));
    if (JSON.stringify(frames) !== '["allow-scripts"]') throw new Error(`frames ${frames}`);
  });

  await s.step('read a reply aloud, then dictate the next question', async () => {
    await s.goto(`/c/${firstChat}`, { waitFor: `${sel.ai} [data-testid="read-aloud"]` });
    await s.idle(300);
    await press(page, `${sel.ai} [data-testid="read-aloud"]`);
    await waitFor(async () => (await readState(page)) === 'playing', { what: 'reading aloud', timeout: 30000 });
    await press(page, `${sel.ai} [data-testid="read-aloud-stop"]`);
    await waitFor(async () => (await readState(page)) === 'idle', { what: 'stopped' });
    await press(page, '[data-testid="dictation-start"]');
    await waitFor(() => page.$eval('[data-testid="dictation"]', (e) => e.dataset.phase === 'recording'), { what: 'recording' });
    await sleep(1500);
    await press(page, '[data-testid="dictation-done"]');
    await waitFor(async () => (await page.$eval(sel.input, (e) => e.value)) === TRANSCRIPT, { what: 'the transcript in the draft' });
    await page.keyboard.press('Enter');
    await waitReplies(2);
    const questions = await page.$$eval('[data-testid="message-user"]', (els) => els.map((e) => e.innerText));
    if (!questions.some((q) => q.includes(TRANSCRIPT))) throw new Error(`questions ${questions}`);
  });

  let link;
  await s.step('Ann shares the chat with Bob', async () => {
    // The chat has no link yet: the dialog's first look answers 404.
    s.expectHttp(404, new RegExp(`^/api/v1/chats/${firstChat}/share$`), 'GET');
    await s.goto(`/c/${firstChat}`, { waitFor: '[data-testid="share-open"]' });
    await press(page, '[data-testid="share-open"]');
    await page.waitForSelector('[data-testid="share-dialog"] [data-testid="share-dialog-body"]', { visible: true });
    await press(page, '[data-testid="share-create"]');
    await page.waitForSelector('[data-testid="share-link"]', { visible: true });
    const search = await page.waitForSelector('#share-people-search', { visible: true });
    await search.type('Bob');
    await press(page, '[data-testid="share-add-person"][data-kind="user"]');
    await waitFor(() => page.$$eval('[data-testid="share-grant"]', (els) => els.some((e) => /Bob Baker/.test(e.innerText))), { what: 'Bob on the link' });
    link = await page.$eval('[data-testid="share-link"]', (e) => e.value);
    await shots(s, SHOTS, 'day-share', {
      prepare: async () => {
        if (!(await page.$('[data-testid="share-dialog"]'))) await press(page, '[data-testid="share-open"]');
        // After the phone shot's reload the dialog no longer knows the address (the server shows it once).
        await page.waitForSelector('[data-testid="share-link"], [data-testid="share-address-hidden"]', { visible: true });
      },
    });
    await axe(s, 'share dialog');
  });

  const bob = await person(s, 'Bob');
  await s.step('Bob opens the link, then continues the chat in his own copy', async () => {
    await bob.page.goto(`${s.BASE}/auth`, { waitUntil: 'domcontentloaded' });
    await bob.page.waitForSelector('#email', { visible: true });
    await bob.page.type('#email', BOB.email);
    await bob.page.type('#password', BOB.password);
    await bob.page.click('[data-testid="auth-submit"]');
    await bob.page.waitForSelector('[data-testid="sidebar"]', { visible: true, timeout: 20000 });
    await bob.page.goto(link, { waitUntil: 'domcontentloaded' });
    await bob.page.waitForSelector('[data-testid="share-message-assistant"]', { visible: true });
    await expectText(bob.page, /What is the keeper's cat called\?/);
    await bob.page.waitForSelector('[data-testid="share-continue"]:not([disabled])', { visible: true });
    await bob.page.click('[data-testid="share-continue"]');
    await waitFor(() => /^\/c\//.test(new URL(bob.page.url()).pathname), { what: 'the copy opened' });
    const copyId = new URL(bob.page.url()).pathname.slice(3);
    const copy = await seed.call('GET', `/api/v1/chats/${copyId}`, undefined, BOB);
    if (!/^Copy of /.test(copy.title || '')) throw new Error(`copy title: ${copy.title}`);
    await bob.page.waitForSelector(sel.ai, { visible: true });
    await send('And what does the cat eat?', bob.page);
    await waitReplies(3, 60000, bob.page);
    const original = await seed.call('GET', `/api/v1/chats/${firstChat}/thread`, undefined, ANN);
    if (original.items.some((m) => /what does the cat eat/.test(m.content || ''))) throw new Error("Bob's question reached Ann's chat");
  });

  await bob.ctx.close();
  await finish(s);
} catch (err) {
  await finish(s, err);
} finally {
  await stt.close?.();
  searx.close();
}
