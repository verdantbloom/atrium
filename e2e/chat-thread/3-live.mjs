// chat-thread e2e (3/5): long chats and replies that live elsewhere. A long branch opens on its newest page and loads
// older pages on demand (CHAT-25, CHAT-29); follow-ups and tags; a reply started on another device streams into the open
// chat (RUN-40); a reload mid-reply joins the run again from its snapshot (RUN-5, RUN-6); a second tab follows a
// reply; several models answer side by side and either can carry the conversation on (RUN-11).
// Runs with a slower mock (3-live.env) so the reload and the second tab happen mid-reply.
import { axe, finish, launch, noSidewaysScroll, seeder, shots, signIn, waitFor, waitStill } from '../lib.mjs';
import { SHOTS, importChat, questions, replies, reply, scrollOf, sel, send, waitReplies, waitWords, words } from './lib/thread.mjs';

const s = await launch(process.argv[2], { tag: 'chat-thread:live', out: SHOTS });
const { page } = s;
const requests = [];
page.on('request', (r) => requests.push({ method: r.method(), path: new URL(r.url()).pathname, at: Date.now() }));

try {
  const seed = await seeder(s.BASE);
  await seed.shareModels();
  await seed.settings('tasks', { tagsEnabled: false, followUpsEnabled: false });
  const ann = await seed.user({ name: 'Ann Live' });
  const TURNS = 70;
  const turns = Array.from({ length: TURNS }, (_, i) => [`Question number ${i + 1}?`, `Answer number ${i + 1}.`]);
  turns[TURNS - 1][1] = reply({
    content: 'The last answer.',
    parts: [{ type: 'text', text: 'The last answer.' }],
    followUps: ['What about the harbour?', 'And the tides?'],
  });
  const longId = await importChat(seed, ann, { title: 'A long voyage', turns, tags: ['travel', 'Sea log'] });
  const thread = async (id) => seed.call('GET', `/api/v1/chats/${id}/thread`, undefined, ann);

  await s.step('sign in', () => signIn(s, ann));

  await s.step('CHAT-25/CHAT-29: a long chat opens on its newest 60 messages; older ones load on demand', async () => {
    await s.goto(`/c/${longId}`, { waitFor: sel.ai });
    await waitFor(async () => (await page.$$(`${sel.user}, ${sel.ai}`)).length === 60, { what: '60 messages' });
    const first = (await questions(page))[0];
    if (first !== 'Question number 41?') throw new Error(`first shown: ${first}`);
    const earlier = await page.$eval('[data-testid="thread-earlier"]', (e) => e.textContent.trim());
    if (!/\(80\)/.test(earlier)) throw new Error(`earlier button: ${earlier}`);
    if ((await scrollOf(page)).gap > 80) throw new Error('not at the bottom');
    // Scrolling to the top loads the previous page and keeps the reader where they were.
    await page.$eval('[data-testid="chat-thread"]', (e) => {
      e.scrollTop = 0;
    });
    await waitFor(async () => (await page.$$(`${sel.user}, ${sel.ai}`)).length === 120, { what: '120 messages' });
    const top = (await scrollOf(page)).top;
    if (top < 200) throw new Error(`the view jumped to the top (${top})`);
    await page.click('[data-testid="thread-earlier"]');
    await waitFor(async () => (await page.$$(`${sel.user}, ${sel.ai}`)).length === 140, { what: 'every message' });
    if (await page.$('[data-testid="thread-earlier"]')) throw new Error('the button stays after everything is loaded');
    if ((await questions(page))[0] !== 'Question number 1?') throw new Error('the first question is missing');
  });

  await s.step('RUN-30: follow-ups under the last answer; choosing one sends it; tags in the header', async () => {
    const tags = await page.$$eval('[data-testid="chat-tag"]', (els) => els.map((e) => e.textContent.trim()));
    if (tags.join(',') !== 'travel,Sea log') throw new Error(`tags: ${tags}`);
    const follow = await page.$$eval('[data-testid="follow-up"]', (els) => els.map((e) => e.textContent.trim()));
    if (follow.join('|') !== 'What about the harbour?|And the tides?') throw new Error(`follow-ups: ${follow}`);
    await shots(s, SHOTS, 'chat-long', { prepare: () => page.waitForSelector('[data-testid="follow-up"]', { visible: true }) });
    await axe(s, 'chat-long');
    await noSidewaysScroll(s, 'chat-long');
    // (The screenshots reloaded the page for the phone size and back: start from a settled page.)
    await s.goto(`/c/${longId}`, { waitFor: '[data-testid="follow-up"]' });
    await s.idle();
    await waitStill(s, '[data-testid="follow-up"]');
    const n = (await replies(page)).length;
    await page.click('[data-testid="follow-up"]');
    await waitFor(async () => (await questions(page)).at(-1) === 'What about the harbour?', { what: 'the follow-up sent' });
    await waitReplies(s, n + 1, { timeout: 40000 });
    if (await page.$('[data-testid="follow-up"]')) throw new Error('old follow-ups stay under a newer answer');
  });

  let chatId;
  await s.step('RUN-40: a reply started on another device streams into the open chat', async () => {
    chatId = (await seed.chat({ title: 'Harbour notes', message: 'Hello from the phone' }, ann)).id;
    await s.goto(`/c/${chatId}`, { waitFor: sel.ai });
    await waitReplies(s, 1);
    const leaf = (await seed.call('GET', `/api/v1/chats/${chatId}`, undefined, ann)).activeLeafId;
    const res = await seed.call('POST', `/api/v1/chats/${chatId}/messages`, { parentId: leaf, content: 'Sent from my laptop', models: ['mock'] }, ann);
    await waitFor(async () => (await questions(page)).at(-1) === 'Sent from my laptop', { what: 'the question appears', timeout: 15000 });
    await waitFor(async () => (await replies(page)).length === 2 && (await replies(page))[1].streaming, { what: 'the reply streams here' });
    await waitReplies(s, 2);
    const run = await seed.waitRun(res.run.id, ann);
    const stored = (await thread(chatId)).items.at(-1);
    if (run.status !== 'completed' || words(stored.content) !== words((await replies(page))[1].text)) throw new Error('the reply differs from the stored one');
  });

  await s.step('RUN-5/RUN-6: a reload mid-reply joins the run again and finishes it', async () => {
    await send(s, 'Keep going after a reload');
    const before = await waitWords(s, 2, 15);
    const t0 = Date.now();
    await s.navigating(() => page.reload({ waitUntil: 'domcontentloaded' }));
    await page.waitForSelector(sel.ai, { visible: true });
    await waitFor(async () => (await replies(page)).length === 3, { what: 'the branch after the reload' });
    await waitReplies(s, 3);
    const after = (await replies(page))[2];
    if (words(after.text) <= words(before)) throw new Error('the reply did not go on after the reload');
    const joined = requests.find((r) => r.at >= t0 && r.method === 'GET' && /^\/api\/v1\/runs\/[^/]+$/.test(r.path));
    const resumed = requests.find((r) => r.at >= t0 && r.method === 'GET' && /^\/api\/v1\/runs\/[^/]+\/events$/.test(r.path));
    if (!joined || !resumed) throw new Error('no late join (GET /runs/{id}) and resume (GET /runs/{id}/events)');
    if (words((await thread(chatId)).items.at(-1).content) !== words(after.text)) throw new Error('the resumed text differs from the stored reply');
  });

  await s.step('a second tab follows a reply sent in the first', async () => {
    const tab = await s.newPage();
    await tab.goto(`${s.BASE}/c/${chatId}`, { waitUntil: 'domcontentloaded' });
    await tab.waitForSelector(sel.ai, { visible: true });
    await waitFor(async () => (await replies(tab)).length === 3, { what: 'tab 2 shows the branch' });
    await tab.waitForSelector('[data-testid="socket-status"]');
    await waitFor(async () => (await tab.$eval('[data-testid="socket-status"]', (e) => e.textContent.trim())) === 'Connected', { what: 'tab 2 connected' });
    await page.bringToFront();
    await send(s, 'Seen in both tabs');
    await waitFor(async () => (await replies(tab)).length === 4 && (await replies(tab))[3].streaming, { what: 'tab 2 streams the reply', timeout: 15000 });
    await waitReplies(s, 4);
    await waitFor(async () => (await replies(tab))[3]?.status === 'completed', { what: 'tab 2 sees it end', timeout: 30000 });
    if ((await replies(tab))[3].text !== (await replies(page))[3].text) throw new Error('the tabs show different text');
    await tab.close();
  });

  await s.step('RUN-11: two models answer side by side; either one carries the conversation on', async () => {
    await seed.call('PATCH', `/api/v1/chats/${chatId}`, { models: ['mock', 'mock-reasoner'] }, ann);
    await s.navigating(() => page.reload({ waitUntil: 'domcontentloaded' }));
    await waitReplies(s, 4);
    await waitFor(async () => /\+1/.test(await page.$eval('[data-testid="model-picker"]', (e) => e.innerText)), { what: 'the picker shows two models' });
    await send(s, 'Compare yourselves');
    await page.waitForSelector('[data-testid="message-compare"]', { visible: true });
    // Each column is a reply: four before, two side by side.
    await waitReplies(s, 6);
    const cols = await page.$$eval('[data-testid="message-compare"] [data-testid="message-assistant"]', (els) =>
      els.map((e) => ({ id: e.dataset.messageId, model: e.querySelector('[data-testid="message-model"]').textContent.trim() })),
    );
    if (cols.map((c) => c.model).join(',') !== 'mock,mock-reasoner') throw new Error(`columns: ${JSON.stringify(cols)}`);
    const t = await thread(chatId);
    if (t.leafId !== cols[0].id || JSON.stringify(t.items.at(-1).siblingIds) !== JSON.stringify(cols.map((c) => c.id))) throw new Error('the server has other replies');
    await shots(s, SHOTS, 'chat-compare');
    await axe(s, 'chat-compare');
    await noSidewaysScroll(s, 'chat-compare');
    await page.click('[data-testid="compare-choose"]');
    await waitFor(async () => (await seed.call('GET', `/api/v1/chats/${chatId}`, undefined, ann)).activeLeafId === cols[1].id, { what: 'the second answer continues' });
    // After a reload the pair is still side by side (versions of the same run), the second one selected.
    await s.navigating(() => page.reload({ waitUntil: 'domcontentloaded' }));
    await page.waitForSelector('[data-testid="message-compare"]', { visible: true });
    await waitReplies(s, 6);
    const selected = await page.$eval('.chat-thread-compare-col--selected', (e) => e.dataset.messageId);
    if (selected !== cols[1].id) throw new Error('the chosen answer is not the one that continues');
    await send(s, 'Go on from the reasoner');
    await waitFor(async () => (await questions(page)).at(-1) === 'Go on from the reasoner', { what: 'sent' });
    await waitReplies(s, 8); // the chat still asks both models
    const last = (await thread(chatId)).items;
    if (last.at(-2).parentId !== cols[1].id) throw new Error('the new question does not follow the chosen answer');
  });

  await finish(s);
} catch (err) {
  await finish(s, err);
}
