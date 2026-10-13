// Journey: a knowledge base from creation to a cited answer, through the real UI, as the seeded admin.
// (The admin, because a fresh server gives regular users no workspace access to knowledge: granting it is a
// different journey's subject, and every step here is the same for any user who has it.)
//
//  1. Sign in; open Workspace → Knowledge from the sidebar.
//  2. Create a knowledge base in the dialog → its page opens (the URL is its deep link); the server stored it.
//  3. Upload a .md file with a distinctive fact → it is processed and listed (the server's file is processed and
//     linked to the base).                                                           [shots knowledge-files]
//  4. Reload the base's deep link → the name and the file are still there.
//  5. New chat: type `#` + part of the name → the picker lists the base; pick it → the knowledge chip shows
//     above the composer and the `#…` text is gone.                                  [shots knowledge-picker]
//  6. Ask about the fact and send → the completion request's `files` carry the collection (the base's id); the
//     reply shows the file as a source; the sources panel shows the passage with the fact. [shots knowledge-answer]
//  7. Reload the chat → the reply's source chip and the panel's passage are still there, the question still shows
//     the knowledge base it was asked with, and the stored chat has both.
// Every key screen: screenshots at 1440/768/390, axe, no sideways scroll.
//
//   node atrium/e2e/journeys/knowledge.mjs http://127.0.0.1:21444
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
  tempFile,
  typeIn,
  userChips,
} from './lib/kw.mjs';

const base = process.argv[2];
const s = await launch(base, { tag: 'knowledge-journey', out: SHOTS });
const { page } = s;

const KB_NAME = 'Lighthouse logbook';
const KB_DESC = 'Notes kept by the harbour office.';
const FILE = 'keeper.md';
const FACT = 'The keeper of the Zephyr lighthouse is Ottoline Brack. She lights the lamp at 6:15 every evening.';
const QUESTION = 'Who keeps the Zephyr lighthouse?';

const completions = recordCompletions(s);
const fileRows = () => page.$$eval('[data-testid="knowledge-file"] .knowledge-row-name', (els) => els.map((e) => e.textContent.trim()));
/** The files panel lists exactly `names` and no upload is in flight. */
const expectFiles = (names) =>
  waitFor(
    async () => {
      const busy = await page.$$eval('[data-testid="knowledge-upload"]', (els) => els.some((e) => e.dataset.state !== 'failed'));
      return !busy && (await fileRows()).sort().join('|') === [...names].sort().join('|');
    },
    { timeout: 30000, what: `files [${names}]` },
  );
/** The `#` picker open with a row for the base (re-created after a phone-viewport reload). */
async function openPicker() {
  await page.waitForSelector(INPUT, { visible: true });
  if (!(await page.$('[data-testid="composer-suggest"]'))) {
    await page.click(INPUT);
    if (!(await inputValue(s)).includes('#Light')) await page.keyboard.type('#Light');
  }
  await page.focus(INPUT);
  await page.waitForSelector('[data-testid="composer-suggest"]', { visible: true });
  await waitFor(async () => (await page.$$eval('[data-testid="composer-suggest-row"]', (els) => els.map((e) => e.innerText).join('|'))).includes(KB_NAME), {
    what: `the ${KB_NAME} row`,
  });
}

let token;
let kbId;
let fileId;
let chatId;
let err;
try {
  await s.step('sign in and open Workspace → Knowledge', async () => {
    token = await apiToken(base);
    await signIn(s);
    await s.goto('/workspace', { waitFor: '[data-testid="sidebar"]' });
    await s.navigating(async () => {
      await page.click('a[href="/workspace/knowledge"]');
      await waitPath(s, /^\/workspace\/knowledge$/);
    });
    await page.waitForSelector('[data-testid="knowledge-list-page"]', { visible: true });
    await page.waitForSelector('[data-testid="knowledge-new"]', { visible: true });
    await s.idle();
  });

  await s.step('create a knowledge base in the dialog', async () => {
    await page.click('[data-testid="knowledge-new"]');
    await page.waitForSelector('[data-testid="knowledge-form-dialog"]', { visible: true });
    await sleep(250);
    await page.type('#knowledge-name', KB_NAME);
    await page.type('#knowledge-description', KB_DESC);
    await s.navigating(async () => {
      await page.click('[data-testid="knowledge-form-save"]');
      await waitPath(s, /^\/workspace\/knowledge\/[0-9a-f-]{36}$/);
    });
    kbId = pathOf(s).split('/').pop();
    await page.waitForSelector('[data-testid="knowledge-files"]', { visible: true });
    await expectToast(s, new RegExp(`Created “${KB_NAME}”`));
    await expectText(s, /No files yet/);
    const kb = await api(base, token, 'GET', `/api/v1/knowledge/${kbId}`);
    if (kb.name !== KB_NAME || kb.description !== KB_DESC) throw new Error(`stored ${JSON.stringify(kb)}`);
  });

  await s.step('upload a file: processed, then listed', async () => {
    const input = await page.$('[data-testid="knowledge-file-input"]');
    await input.uploadFile(tempFile(FILE, `# Harbour notes\n\n${FACT}\n`));
    await expectFiles([FILE]);
    await waitFor(async () => (await page.$eval('[data-testid="knowledge-files-count"]', (e) => e.innerText)) === '1 file', { what: 'count 1 file' });
    // The server has it processed (text extracted and indexed) and linked to the base.
    const files = await api(base, token, 'GET', `/api/v1/knowledge/${kbId}/files`);
    if (files.total !== 1 || files.items[0].filename !== FILE) throw new Error(`server files ${JSON.stringify(files)}`);
    fileId = files.items[0].id;
    const f = await waitFor(
      async () => {
        const x = await api(base, token, 'GET', `/api/v1/files/${fileId}`);
        return x.data?.status !== 'pending' ? x : null;
      },
      { timeout: 30000, what: 'the file processed on the server' },
    );
    if (f.data?.status && f.data.status !== 'completed') throw new Error(`file status ${JSON.stringify(f.data)}`);
    if (!(f.data?.content || '').includes('Ottoline Brack')) throw new Error(`extracted text ${JSON.stringify(f.data)}`);
    await s.idle();
    await shots(s, SHOTS, 'knowledge-files', { sizes: SIZES_3, prepare: () => expectFiles([FILE]) });
    await axe(s, 'knowledge-files');
    await noSidewaysScroll(s, 'knowledge-files');
  });

  await s.step("reload the base's deep link: the file is still listed", async () => {
    await s.goto(`/workspace/knowledge/${kbId}`, { waitFor: '[data-testid="knowledge-files"]' });
    await expectFiles([FILE]);
    await expectText(s, new RegExp(KB_NAME));
    await expectText(s, new RegExp(KB_DESC.replace('.', '\\.')));
  });

  await s.step('new chat: # picks the knowledge base, its chip shows', async () => {
    await newChat(s);
    await typeIn(s, '#Light');
    await openPicker();
    await shots(s, SHOTS, 'knowledge-picker', { sizes: SIZES_3, prepare: openPicker });
    await openPicker();
    await axe(s, 'knowledge-picker');
    await page.keyboard.press('Enter');
    await page.waitForSelector('[data-testid="composer-knowledge"]', { visible: true });
    const chip = await page.$eval('[data-testid="composer-knowledge"]', (e) => e.innerText);
    if (!chip.includes(KB_NAME)) throw new Error(`chip ${chip}`);
    await waitFor(async () => (await count(s, '[data-testid="composer-suggest"]')) === 0, { what: 'the picker to close' });
    if ((await inputValue(s)).trim() !== '') throw new Error(`the #token stayed in the text: ${JSON.stringify(await inputValue(s))}`);
    await noSidewaysScroll(s, 'knowledge-picker');
  });

  await s.step('ask about the fact: the request carries the base, the reply cites its file', async () => {
    // noSidewaysScroll resized the page: the draft is client state and survives, the chip too.
    await page.waitForSelector('[data-testid="composer-knowledge"]', { visible: true });
    await typeIn(s, QUESTION);
    completions.length = 0;
    await s.navigating(async () => {
      await sendDraft(s);
      await waitPath(s, /^\/c\/[0-9a-f-]{36}$/, 20000);
    });
    chatId = pathOf(s).split('/')[2];
    await waitFor(() => completions.length === 1, { what: 'the completion request' });
    const body = completions[0];
    const kbFile = (body.files || []).find((f) => f.type === 'collection');
    if (!kbFile || kbFile.id !== kbId) throw new Error(`files ${JSON.stringify(body.files)}`);
    if (!(body.user_message?.content || '').includes(QUESTION)) throw new Error(`content ${body.user_message?.content}`);
    await replyDone(s);
    await waitFor(async () => (await lastSources(s)).chips.includes(FILE), { what: `a ${FILE} source chip` });
    const src = await lastSources(s);
    if (src.all !== '1 source') throw new Error(`sources ${JSON.stringify(src)}`);
    const panel = await openSources(s);
    if (!panel.includes(FILE) || !panel.includes('Ottoline Brack')) throw new Error(`panel ${panel}`);
    await axe(s, 'knowledge-sources');
    await closeSources(s);
    await s.idle();
    await shots(s, SHOTS, 'knowledge-answer', {
      sizes: SIZES_3,
      prepare: async () => {
        await page.waitForSelector('[data-testid="mr-source-chip"]', { visible: true });
        await page.$eval('[data-testid="message-assistant"]:last-of-type', (e) => e.scrollIntoView({ block: 'end' }));
      },
    });
    await axe(s, 'knowledge-answer');
    await noSidewaysScroll(s, 'knowledge-answer');
  });

  await s.step('reload the chat: the sources and the knowledge reference persist', async () => {
    await s.goto(`/c/${chatId}`, { waitFor: '[data-testid="message-assistant"]' });
    await s.idle();
    await waitFor(async () => (await lastSources(s)).chips.includes(FILE), { what: `the ${FILE} source chip after the reload` });
    const panel = await openSources(s);
    if (!panel.includes('Ottoline Brack')) throw new Error(`panel after reload ${panel}`);
    await closeSources(s);
    const chips = await userChips(s);
    if (!chips.includes(KB_NAME)) throw new Error(`the question's knowledge chip is gone: ${JSON.stringify(chips)}`);
    // Server truth: the question kept the base, the answer kept its sources.
    const msgs = await storedMessages(api, base, token, chatId);
    const q = msgs.find((m) => m.role === 'user');
    const a = msgs.find((m) => m.role === 'assistant');
    if (!(q.files || []).some((f) => f.type === 'collection' && f.id === kbId)) throw new Error(`stored question files ${JSON.stringify(q.files)}`);
    const names = (a.sources || []).flatMap((x) => (x.metadata || []).map((m) => m.name || m.source));
    if (!names.includes(FILE)) throw new Error(`stored sources ${JSON.stringify(a.sources)}`);
  });
} catch (e) {
  err = e;
}
await finish(s, err);
