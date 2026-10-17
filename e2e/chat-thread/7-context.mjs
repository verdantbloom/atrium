// chat-thread e2e (7): the context meter and summaries of older messages (features/context-usage.md rules 14-26). The
// meter next to Send measures against the model's window and grows while typing and with an attachment (rule 18); a
// long conversation crosses the trigger (CTX-13), the next reply summarises with its status step (CTX-15), the thread
// shows where, the summary opens, refreshes and clears (CTX-20); with summaries off for the chat the reply leaves the
// oldest messages out and says so (CTX-19). The mock's window is set on the model (4,000 tokens: budget 3,000).
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { axe, finish, launch, noSidewaysScroll, seeder, signIn, sleep, waitFor } from '../lib.mjs';
import { importChat, sel, send, waitReplies } from './lib/thread.mjs';
import { USAGE_SHOTS, compact, meter, openMeter, parts } from './lib/usage.mjs';

const s = await launch(process.argv[2], { tag: 'chat-thread:context', out: USAGE_SHOTS });
const { page } = s;

// A 1×1 PNG (an image the meter counts as 800 tokens).
const PNG = Buffer.from('iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNk+M9QDwADhgGAWjR9awAAAABJRU5ErkJggg==', 'base64');
const pngPath = path.join(fs.mkdtempSync(path.join(os.tmpdir(), 'atrium-ctx-')), 'dot.png');
fs.writeFileSync(pngPath, PNG);

const paragraph = (i) =>
  `Day ${i} of the coast walk: we start at the harbour, follow the cliff path past the lighthouse and the old quarry, ` +
  `stop for water at the spring below the ridge, and reach the hut before dark. The ground is rocky after the second ` +
  `bridge, so good boots matter, and the wind picks up in the afternoon. Notes for day ${i}: pack light, start early.`;

async function closeAnything() {
  await page.keyboard.press('Escape');
  await sleep(150);
}

try {
  const seed = await seeder(s.BASE);
  await seed.shareModels(['mock', 'mock-reasoner', 'mock-tools']);
  await seed.settings('tasks', { tagsEnabled: false, followUpsEnabled: false });
  // The admin's window for the mock (rule 14: source `admin`); its replies are 200 tokens.
  const mock = await seed.call('PATCH', '/api/v1/models/mock', { params: { contextWindow: 4000 } });
  if (mock.contextWindow !== 4000 || mock.contextWindowSource !== 'admin') throw new Error(`model window: ${JSON.stringify(mock.contextWindow)} ${mock.contextWindowSource}`);
  const ann = await seed.user({ name: 'Ann Context' });

  await s.step('sign in', () => signIn(s, ann));

  await s.step('rule 18: on a new chat the meter shows the window and grows with the draft and an attachment', async () => {
    await s.goto('/', { waitFor: sel.input });
    await page.waitForSelector('[data-testid="context-meter"]', { visible: true });
    let m = await meter(page);
    if (m.total !== 0 || m.text !== '0 / 4k') throw new Error(`empty meter: ${JSON.stringify(m)}`);
    await page.click(sel.input);
    await page.type(sel.input, 'x'.repeat(40));
    m = await waitFor(async () => ((await meter(page)).total === 14 ? meter(page) : null), { what: 'the meter to count the draft' });
    await page.type(sel.input, 'y'.repeat(360));
    m = await waitFor(async () => ((await meter(page)).total === 104 ? meter(page) : null), { what: 'the meter to grow while typing' });
    const input = await page.$('[data-testid="composer-file-input"]');
    await input.uploadFile(pngPath);
    await page.waitForSelector('[data-testid="composer-file"]', { visible: true });
    m = await waitFor(async () => ((await meter(page)).total === 904 ? meter(page) : null), { what: 'the image to add 800 tokens' });
    await openMeter(page);
    const p = await parts(page);
    if (p.draft !== 104 || p['draft-attachments'] !== 800 || p.reserve !== 1000) throw new Error(`breakdown: ${JSON.stringify(p)}`);
    const exactNote = await page.$eval('[data-testid="context-exact"]', (e) => e.textContent);
    if (!/Estimated/.test(exactNote)) throw new Error(`exactness: ${exactNote}`);
    await axe(s, 'context-meter');
    await closeAnything();
    // Clear the draft (and its attachment).
    await page.click(sel.input, { clickCount: 3 });
    await page.keyboard.press('Backspace');
    await page.click('[data-testid="composer-file-remove"]');
    await s.idle();
  });

  // A long conversation, imported: 12 turns with answers of about 1,100 characters (some 3,600 tokens by the
  // 4-characters estimate: past the budget of 3,000).
  const turns = Array.from({ length: 12 }, (_, i) => [`Question ${i + 1}: what about day ${i + 1}?`, [1, 2, 3].map(() => paragraph(i + 1)).join('\n\n')]);
  const chatId = await importChat(seed, ann, { title: 'Coast walk', turns });

  let before;
  await s.step('CTX-13: past the trigger the meter says older messages will be summarised on the next reply', async () => {
    before = await seed.call('GET', `/api/v1/chats/${chatId}/context`, undefined, ann);
    if (before.nextAction !== 'summarize' || before.window !== 4000 || before.budget !== 3000) throw new Error(`context: ${JSON.stringify(before)}`);
    await s.goto(`/c/${chatId}`, { waitFor: sel.ai });
    const m = await waitFor(async () => ((await meter(page)).total === before.used ? meter(page) : null), { what: 'the meter to show the measure' });
    if (m.level !== 'full' || m.text !== `${compact(before.used)} / 4k`) throw new Error(`meter: ${JSON.stringify(m)}`);
    await openMeter(page);
    const p = await parts(page);
    if (p.history !== before.parts.history || p.system !== before.parts.system || p.tools !== before.parts.tools) throw new Error(`parts ${JSON.stringify(p)} vs ${JSON.stringify(before.parts)}`);
    const status = await page.$eval('[data-testid="context-status"]', (e) => e.textContent);
    if (status !== 'Older messages will be summarised on the next reply.') throw new Error(`status: ${status}`);
    await closeAnything();
  });

  let summary;
  await s.step('CTX-15: the next reply summarises (status step), and the thread shows where', async () => {
    const since = Date.now();
    await send(s, 'Which day is the hardest?');
    await waitReplies(s, 13, { timeout: 40000 });
    const f = await s.frame((x) => x.event === 'context.summarized' && x.topic === `chat:${chatId}`, { since, what: 'context.summarized' }).catch(() => null);
    const list = (await seed.call('GET', `/api/v1/chats/${chatId}/context/summary`, undefined, ann)).items;
    if (list.length !== 1) throw new Error(`${list.length} summaries (event ${!!f})`);
    summary = list[0];
    const last = await page.$$(sel.ai);
    const step = await last.at(-1).evaluate((e) => e.innerText);
    if (!step.includes('Summarised earlier messages')) throw new Error(`no summary step on the reply: ${step.slice(0, 200)}`);
    const divider = await page.waitForSelector('[data-testid="summary-divider"]', { visible: true });
    const covers = await divider.evaluate((e) => e.dataset.covers);
    if (covers !== summary.coversUpToMessageId) throw new Error(`divider after ${covers}, summary covers ${summary.coversUpToMessageId}`);
    // It sits right after the covered message.
    const prev = await divider.evaluate((e) => e.previousElementSibling?.dataset.messageId);
    if (prev !== summary.coversUpToMessageId) throw new Error(`the divider follows ${prev}`);
    const saved = await page.$eval('[data-testid="summary-saved"]', (e) => e.textContent.trim());
    const ctx = await seed.call('GET', `/api/v1/chats/${chatId}/context`, undefined, ann);
    const n = ctx.summary.tokensSaved;
    if (saved !== `saved ${compact(n)} tokens`) throw new Error(`saved "${saved}", server ${n}`);
    await axe(s, 'summary-divider');
    await noSidewaysScroll(s, 'summary-divider', [320, 390, 1440]);
  });

  await s.step('CTX-20: View opens the summary; Refresh writes a new one', async () => {
    await page.click('[data-testid="summary-view"]');
    await page.waitForSelector('[data-testid="summary-text"]', { visible: true });
    const id = await page.$eval('[data-testid="summary-text"]', (e) => e.dataset.summaryId);
    const text = await page.$eval('[data-testid="summary-text"]', (e) => e.textContent);
    if (id !== summary.id || text !== summary.text) throw new Error('the dialog shows another summary');
    const meta = await page.$eval('[data-testid="summary-meta"]', (e) => e.textContent);
    if (!meta.includes(`Stands for ${summary.coveredMessages} messages`)) throw new Error(`meta: ${meta}`);
    await axe(s, 'summary-dialog');
    await page.click('[data-testid="summary-refresh"]');
    await waitFor(async () => (await page.$eval('[data-testid="summary-text"]', (e) => e.dataset.summaryId)) !== summary.id, { timeout: 30000, what: 'a new summary' });
    const list = (await seed.call('GET', `/api/v1/chats/${chatId}/context/summary`, undefined, ann)).items;
    const shown = await page.$eval('[data-testid="summary-text"]', (e) => e.dataset.summaryId);
    if (list[0].id !== shown || !list[0].inUse) throw new Error(`refreshed: shown ${shown}, server ${JSON.stringify(list.map((x) => x.id))}`);
  });

  await s.step('CTX-20: Clear deletes every summary; the divider goes', async () => {
    await page.click('[data-testid="summary-clear"]');
    await page.waitForSelector('[data-testid="confirm-dialog-confirm"]', { visible: true });
    await page.click('[data-testid="confirm-dialog-confirm"]');
    await page.waitForSelector('[data-testid="summary-none"]', { visible: true, timeout: 10000 });
    const list = (await seed.call('GET', `/api/v1/chats/${chatId}/context/summary`, undefined, ann)).items;
    if (list.length) throw new Error(`${list.length} summaries left`);
    await page.click('[data-testid="summary-close"]');
    await waitFor(async () => !(await page.$('[data-testid="summary-divider"]')), { what: 'the divider to go' });
  });

  await s.step('CTX-19: with summaries off for the chat the reply leaves the oldest messages out and says so', async () => {
    await openMeter(page);
    await page.waitForSelector('[data-testid="context-summaries-toggle"] [role="switch"]', { visible: true });
    await page.click('[data-testid="context-summaries-toggle"] [role="switch"]');
    await waitFor(async () => (await seed.call('GET', `/api/v1/chats/${chatId}`, undefined, ann)).contextSummaryEnabled === false, { what: 'the switch saved' });
    await waitFor(async () => (await page.$eval('[data-testid="context-status"]', (e) => e.textContent).catch(() => '')).startsWith('The oldest messages will be left out'), {
      what: 'the meter to say messages will be dropped',
    });
    await closeAnything();
    const since = Date.now();
    await send(s, 'And the easiest day?');
    await waitReplies(s, 14, { timeout: 40000 });
    const warning = await page.waitForSelector('[data-testid="message-warnings"] [data-code="context_truncated"]', { visible: true, timeout: 10000 });
    const text = await warning.evaluate((e) => e.textContent);
    if (!text.includes('the oldest messages were left out') || !text.includes('Automatic summaries are off for this chat')) throw new Error(`warning: ${text}`);
    if ((await seed.call('GET', `/api/v1/chats/${chatId}/context/summary`, undefined, ann)).items.length) throw new Error('a summary was made while off');
    if (s.frames.some((x) => x.at >= since && x.event === 'context.summarized')) throw new Error('context.summarized while off');
  });
} catch (err) {
  await finish(s, err);
}
await finish(s);
