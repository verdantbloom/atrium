// chat-thread e2e (3/5): long chats stay fast (windowed rendering, smooth streaming), follow-up suggestions, tags,
// and a reply started elsewhere (another tab or device) appearing live without a reload.
import { launch, signIn, finish, waitFor, shots, axe, noSidewaysScroll, apiToken, api } from '../lib.mjs';
import { SHOTS, sel, send, texts, waitReply, makeHistory, seedChat, scrollOf, sleep, randomUUID } from './lib/thread.mjs';

const base = process.argv[2];
const s = await launch(base, { tag: 'chat-thread:long', out: SHOTS });
const { page } = s;
const TURNS = 300; // 600 messages
const WINDOW = 60;

try {
  const token = await apiToken(base);
  const longUrl = 'https://example.org/' + 'a-very-long-path-segment-without-any-spaces-'.repeat(4);
  const longId = await seedChat(base, token, {
    title: 'A very long conversation',
    history: makeHistory(TURNS, {
      question: (i) => `Question ${i}: how does part ${i} of the system behave under load?`,
      answer: (i) => `Answer ${i}. ` + 'It depends on the cache, the queue and the network. '.repeat(1 + (i % 6)) + (i % 25 === 0 ? `See ${longUrl}` : ''),
    }),
  });

  await s.step('sign in', () => signIn(s));

  await s.step(`a ${TURNS * 2}-message chat opens quickly and draws only the latest ${WINDOW}`, async () => {
    const t0 = Date.now();
    await s.goto(`/c/${longId}`);
    await waitFor(async () => (await texts(s, sel.ai)).at(-1)?.startsWith(`Answer ${TURNS}.`), { what: 'the last answer', timeout: 20000 });
    const ms = Date.now() - t0;
    console.error(`[chat-thread:long] opened ${TURNS * 2} messages in ${ms} ms`);
    if (ms > 6000) throw new Error(`opening took ${ms} ms`);
    const rows = (await page.$$(sel.user)).length + (await page.$$(sel.ai)).length;
    if (rows !== WINDOW) throw new Error(`${rows} message rows in the DOM`);
    const earlier = await page.$eval('[data-testid="thread-earlier"]', (e) => e.textContent.trim());
    if (!earlier.includes(String(TURNS * 2 - WINDOW))) throw new Error(`earlier button: ${earlier}`);
    await waitFor(async () => (await scrollOf(s)).gap < 4, { what: 'opened at the bottom' });
    await shots(s, SHOTS, 'long-chat');
    await axe(s, 'long-chat');
    await noSidewaysScroll(s, 'long-chat');
  });

  await s.step('scrolling to the top draws earlier messages and keeps the reader in place', async () => {
    await waitFor(async () => (await page.$$(sel.ai)).length > 0, { what: 'messages after the screenshots' });
    const firstId = await page.$eval(sel.user, (e) => e.dataset.messageId);
    const box = await (await page.$('[data-testid="chat-thread"]')).boundingBox();
    await page.mouse.move(box.x + box.width / 2, box.y + box.height / 2);
    // Scroll up until the earlier batch appears, then stop.
    for (let i = 0; i < 40 && (await page.$$(sel.user)).length <= WINDOW / 2; i++) {
      await page.mouse.wheel({ deltaY: -2500 });
      await sleep(120);
    }
    await waitFor(async () => (await page.$$(sel.user)).length > WINDOW / 2, { what: 'earlier messages' });
    await sleep(200);
    // The message that was first is still on screen near where it was (not jumped away).
    const pos = await page.$eval(`[data-message-id="${firstId}"]`, (e) => e.getBoundingClientRect().top);
    if (pos < -200 || pos > 1200) throw new Error(`reading position lost (first message now at ${pos}px)`);
    await page.click('[data-testid="thread-earlier"]');
    await waitFor(async () => (await page.$$(sel.user)).length >= WINDOW * 1.5, { what: 'more on click' });
  });

  await s.step('streaming into a long chat stays smooth (no long main-thread stalls)', async () => {
    await page.evaluate(() => {
      window.__long = [];
      new PerformanceObserver((l) => l.getEntries().forEach((e) => window.__long.push(Math.round(e.duration)))).observe({ type: 'longtask', buffered: false });
    });
    await send(s, 'One more answer at the end of a long chat');
    await page.waitForSelector('[data-streaming="true"]');
    await waitFor(async () => !(await page.$('[data-streaming="true"]')), { what: 'the end of the reply', timeout: 30000 });
    await waitFor(async () => (await scrollOf(s)).gap < 90, { what: 'pinned at the bottom' });
    const long = await page.evaluate(() => window.__long);
    const worst = Math.max(0, ...long);
    console.error(`[chat-thread:long] long tasks while streaming: ${long.length} (worst ${worst} ms)`);
    if (worst > 300) throw new Error(`a ${worst} ms stall while streaming`);
  });

  await s.step('follow-up suggestions under the last answer; choosing one sends it', async () => {
    const id = await seedChat(base, token, {
      title: 'Caching basics',
      history: makeHistory(2, { last: { followUps: ['What about memory use?', 'Show me a small example'] } }),
    });
    await s.goto(`/c/${id}`, { waitFor: '[data-testid="follow-ups"]' });
    const items = await texts(s, '[data-testid="follow-up"]');
    if (items.join('|') !== 'What about memory use?|Show me a small example') throw new Error(`follow-ups: ${items}`);
    await shots(s, SHOTS, 'follow-ups');
    await axe(s, 'follow-ups');
    await page.click('[data-testid="follow-up"]');
    await waitReply(s, 3);
    if ((await texts(s, sel.user)).at(-1) !== 'What about memory use?') throw new Error('the suggestion was not sent');
    if ((await page.$$('[data-testid="follow-ups"]')).length) throw new Error('old suggestions still shown');
  });

  let liveId;
  await s.step('tags show in the header', async () => {
    liveId = await seedChat(base, token, { title: 'Tagged chat', history: makeHistory(1) });
    await api(base, token, 'POST', `/api/v1/chats/${liveId}/tags`, { name: 'performance' });
    await api(base, token, 'POST', `/api/v1/chats/${liveId}/tags`, { name: 'kotlin' });
    await s.goto(`/c/${liveId}`, { waitFor: '[data-testid="chat-tag"]' });
    const tags = await texts(s, '[data-testid="chat-tag"]');
    if (tags.join(',') !== 'performance,kotlin') throw new Error(`tags: ${tags}`);
  });

  await s.step('a reply started elsewhere shows up live in the open chat', async () => {
    const chat = await api(base, token, 'GET', `/api/v1/chats/${liveId}`);
    const leaf = chat.chat.history.currentId;
    const u = randomUUID();
    const a = randomUUID();
    const res = await api(base, token, 'POST', '/api/chat/completions', {
      stream: true,
      model: 'mock',
      params: {},
      tool_servers: [],
      features: { voice: false, image_generation: false, code_interpreter: false, web_search: false },
      variables: {},
      model_item: { id: 'mock', name: 'mock', owned_by: 'openai', urlIdx: 0 },
      session_id: 'another-device',
      chat_id: liveId,
      id: a,
      message_ids: [{ model_id: 'mock', message_id: a, modelIdx: 0 }],
      parent_id: leaf,
      user_message: { id: u, parentId: leaf, childrenIds: [a], role: 'user', content: 'Sent from my phone', timestamp: Math.floor(Date.now() / 1000), models: ['mock'] },
      background_tasks: {},
    });
    if (!res.status) throw new Error(`completion not started: ${JSON.stringify(res)}`);
    await waitFor(async () => (await texts(s, sel.user)).at(-1) === 'Sent from my phone', { what: 'the question from elsewhere' });
    await waitFor(async () => !!(await page.$(`[data-message-id="${a}"]`)), { what: 'the answer row' });
    await waitFor(async () => (await page.$eval(`[data-message-id="${a}"]`, (e) => e.dataset.streaming)) === 'false', { what: 'the answer finished', timeout: 30000 });
    const shown = await page.$eval(`[data-message-id="${a}"]`, (e) => e.innerText);
    const stored = (await api(base, token, 'GET', `/api/v1/chats/${liveId}`)).chat.history.messages[a].content;
    if (!shown.startsWith(stored.slice(0, 60))) throw new Error('the live answer differs from the stored one');
    await sleep(300);
  });
} catch (err) {
  await finish(s, err);
}
await finish(s);
