// Foundation e2e (4/4): replies streamed end to end through the new run client (spec/streaming.md) in the shell's
// stand-in chat page. Send (SSE in the send response), the title arriving, stop (a cancelled reply keeps its text),
// a page reload mid-stream (late join from the snapshot, then resume with Last-Event-ID), and a second tab following
// the same run. Runs with a slower mock (4-runs.env) so these happen mid-stream.
//
//   MOCK_LLM_ARGS="--latency-ms 25" scripts/backend.sh 22410 start && node e2e/foundation/4-runs.mjs http://127.0.0.1:22410
import { axe, finish, launch, noSidewaysScroll, pathOf, seeder, shots, signIn, waitFor, waitPath } from '../lib.mjs';
import { SHOTS, expectMain, lastReply, waitConnected } from './shared.js';

const s = await launch(process.argv[2], { tag: 'foundation-runs', out: SHOTS });
const { page } = s;
const requests = [];
page.on('request', (r) => requests.push({ method: r.method(), path: new URL(r.url()).pathname, accept: r.headers().accept || '', at: Date.now() }));

async function send(text, p = page) {
  await p.waitForSelector('#composer-input:not([disabled])', { visible: true });
  await p.type('#composer-input', text);
  await p.keyboard.press('Enter');
}
const replyText = async (p = page) => (await lastReply(p))?.text?.length ?? 0;
const sidebarHas = (re) => page.evaluate((src) => new RegExp(src).test(document.querySelector('[data-testid="sidebar"]')?.innerText || ''), re.source);

try {
  const seed = await seeder(s.BASE);
  await seed.shareModels();
  // Titles stay on (the sidebar step checks them); tags and follow-ups would only make every run longer here.
  await seed.settings('tasks', { tagsEnabled: false, followUpsEnabled: false });
  const ann = await seed.user({ name: 'Ann Lee' });
  let chatId;

  await s.step('sign in', async () => {
    await signIn(s, ann);
    await waitConnected(s);
  });

  await s.step('send: the reply streams through the run client', async () => {
    const t0 = Date.now();
    await send('Tell me about the harbour');
    await waitPath(s, /^\/c\/[0-9a-f-]{36}$/);
    chatId = pathOf(s).slice(3);
    await expectMain(s, /Tell me about the harbour/);
    await waitFor(async () => (await lastReply(page))?.status === 'streaming' && (await replyText()) > 0, { what: 'streaming text' });
    const a = await replyText();
    await waitFor(async () => (await replyText()) > a, { what: 'the text grows' });
    await page.waitForSelector('[data-testid="composer-stop"]', { visible: true });
    await waitFor(async () => (await lastReply(page))?.status === 'completed', { what: 'reply completed', timeout: 30000 });
    await page.waitForSelector('[data-testid="composer-send"]', { visible: true });
    const sent = requests.find((r) => r.at >= t0 && r.method === 'POST' && r.path === `/api/v1/chats/${chatId}/messages`);
    if (!sent || !sent.accept.includes('text/event-stream')) throw new Error(`the send was not an event stream request: ${JSON.stringify(sent)}`);
    const thread = await seed.call('GET', `/api/v1/chats/${chatId}/thread`, undefined, ann);
    const stored = thread.items[thread.items.length - 1];
    if (stored.content !== (await lastReply(page)).text) throw new Error('the streamed text differs from the stored reply');
  });

  await s.step('the generated title reaches the sidebar', async () => {
    await waitFor(() => sidebarHas(/Tell me about the harbour/), { what: 'title in the sidebar', timeout: 20000 });
    await s.idle();
    await shots(s, SHOTS, 'chat');
    await axe(s, 'chat');
    await noSidewaysScroll(s, 'chat');
  });

  await s.step('stop: the reply ends cancelled and keeps its partial text', async () => {
    await send('A long answer please');
    await waitFor(async () => (await lastReply(page))?.count === 2 && (await replyText()) > 20, { what: 'second reply streaming' });
    await page.click('[data-testid="composer-stop"]');
    await waitFor(async () => (await lastReply(page))?.status === 'cancelled', { what: 'reply cancelled', timeout: 10000 });
    const r = await lastReply(page);
    if (!r.text.length) throw new Error('the partial text was lost');
    const thread = await seed.call('GET', `/api/v1/chats/${chatId}/thread`, undefined, ann);
    const stored = thread.items[thread.items.length - 1];
    if (stored.status !== 'cancelled' || stored.finishReason !== 'cancelled') throw new Error(`stored ${stored.status}/${stored.finishReason}`);
    await page.waitForSelector('[data-testid="composer-send"]', { visible: true });
  });

  await s.step('reload mid-stream: the page joins the run again and finishes it', async () => {
    await send('Keep going after a reload');
    await waitFor(async () => (await lastReply(page))?.count === 3 && (await replyText()) > 20, { what: 'third reply streaming' });
    const before = await replyText();
    const t0 = Date.now();
    await s.navigating(() => page.reload({ waitUntil: 'domcontentloaded' }));
    await page.waitForSelector('[data-testid="message-assistant"]', { visible: true });
    await waitFor(async () => (await lastReply(page))?.count === 3, { what: 'the branch after reload' });
    await waitFor(async () => (await lastReply(page))?.status === 'completed', { what: 'resumed reply completed', timeout: 30000 });
    const after = await lastReply(page);
    if (after.text.length <= before) throw new Error('the reply did not continue after the reload');
    const attached = requests.find((r) => r.at >= t0 && r.method === 'GET' && /^\/api\/v1\/runs\/[^/]+$/.test(r.path));
    const resumed = requests.find((r) => r.at >= t0 && r.method === 'GET' && /^\/api\/v1\/runs\/[^/]+\/events$/.test(r.path));
    if (!attached || !resumed) throw new Error('no late join (GET /runs/{id}) and resume (GET /runs/{id}/events)');
    const thread = await seed.call('GET', `/api/v1/chats/${chatId}/thread`, undefined, ann);
    if (thread.items[thread.items.length - 1].content !== after.text) throw new Error('the resumed text differs from the stored reply');
  });

  await s.step('a second tab follows a reply sent in the first', async () => {
    const tab = await s.newPage();
    await tab.goto(`${s.BASE}/c/${chatId}`, { waitUntil: 'domcontentloaded' });
    await tab.waitForSelector('[data-testid="message-assistant"]', { visible: true });
    await waitConnected(s, tab);
    await waitFor(async () => (await lastReply(tab))?.count === 3, { what: 'tab 2 loaded the branch' });
    await page.bringToFront();
    await send('Seen in both tabs');
    await expectMain(s, /Seen in both tabs/, 15000, tab);
    await waitFor(async () => (await lastReply(tab))?.count === 4 && (await lastReply(tab)).status === 'streaming', { what: 'tab 2 streams the reply' });
    await waitFor(async () => (await lastReply(tab))?.status === 'completed', { what: 'tab 2 sees it complete', timeout: 30000 });
    await waitFor(async () => (await lastReply(page))?.status === 'completed', { what: 'tab 1 completed', timeout: 30000 });
    const [one, two] = [await lastReply(page), await lastReply(tab)];
    if (one.text !== two.text) throw new Error('the tabs show different text');
    await tab.close();
  });

  // BACKEND-GAP ar-core-1: atrium-server runs builtin:note_create without asking (no input.requested). Re-enable this
  // step when it is fixed: a run started elsewhere with a tool that needs confirmation shows Allow / Deny here.
  const BACKEND_GAP_AR_CORE_1 = true;
  if (!BACKEND_GAP_AR_CORE_1) {
    await s.step('a tool that needs confirmation waits for Allow', async () => {
      const res = await seed.call('POST', `/api/v1/chats/${chatId}/messages`, { parentId: null, content: 'Make a note', models: ['mock-tools'], toolIds: ['builtin:note_create'] }, ann);
      await page.waitForSelector('.seam-input, [data-testid="tool-confirmation"]', { visible: true, timeout: 20000 });
      await page.evaluate(() => [...document.querySelectorAll('.seam-input button, [data-testid="tool-confirmation"] button')].find((b) => /Allow/.test(b.textContent)).click());
      await seed.waitRun(res.run.id, ann);
      await waitFor(async () => !(await page.$('.seam-input, [data-testid="tool-confirmation"]')), { what: 'request answered' });
    });
  } else {
    console.error(`[${s.tag}] skipped: "a tool that needs confirmation waits for Allow" (BACKEND-GAP ar-core-1)`);
  }

  await finish(s);
} catch (err) {
  await finish(s, err);
}
