// chat-thread e2e (2/5): temporary chats (features/runs.md rule 12, RUN-36; features/chats.md rule 38, CHAT-51).
// The toggle starts one; replies stream from `POST /completions` with the whole conversation; nothing is stored or
// listed; stop, regenerate and delete work in the tab; leaving asks first; the command palette offers one; a user who
// may only chat temporarily gets temporary chats only and never tries to create a stored one.
import { axe, finish, launch, noSidewaysScroll, seeder, shots, signIn, signOut, waitFor, waitPath } from '../lib.mjs';
import { SHOTS, action, questions, replies, sel, send, waitReplies, waitWords } from './lib/thread.mjs';

const s = await launch(process.argv[2], { tag: 'chat-thread:temporary', out: SHOTS });
const { page } = s;
const requests = [];
page.on('request', (r) => {
  const u = new URL(r.url());
  requests.push({ method: r.method(), path: u.pathname, body: r.postData() || '' });
});
const search = () => new URL(page.url()).search;

try {
  const seed = await seeder(s.BASE);
  await seed.shareModels();
  await seed.settings('tasks', { tagsEnabled: false, followUpsEnabled: false, titleEnabled: false });
  const ann = await seed.user({ name: 'Ann Temp' });
  const tim = await seed.user({ name: 'Tim Only-Temporary' });
  await seed.group({ name: 'Temporary only', memberIds: [tim.id], permissions: { 'chat.temporary_enforced': true } });
  const chatCount = async (as) => (await seed.call('GET', '/api/v1/chats?limit=200&archived=any', undefined, as)).items.length;

  await s.step('sign in; the toggle starts a temporary chat', async () => {
    await signIn(s, ann);
    await page.waitForSelector('[data-testid="temporary-toggle"]', { visible: true });
    await page.click('[data-testid="temporary-toggle"]');
    await waitFor(() => search() === '?temporary=1', { what: '?temporary=1' });
    await page.waitForSelector('[data-testid="temporary-notice"]', { visible: true });
    const pressed = await page.$eval('[data-testid="temporary-toggle"]', (e) => e.getAttribute('aria-pressed'));
    if (pressed !== 'true') throw new Error(`toggle pressed=${pressed}`);
    await shots(s, SHOTS, 'temporary-empty');
    await axe(s, 'temporary-empty');
  });

  await s.step('RUN-36: the reply streams from /completions and nothing is stored', async () => {
    const mark = requests.length;
    await send(s, 'A secret question');
    await page.waitForSelector(sel.stop, { visible: true });
    await waitReplies(s, 1);
    await send(s, 'And a follow-up');
    await waitReplies(s, 2);
    const mine = requests.slice(mark);
    const completions = mine.filter((r) => r.method === 'POST' && r.path === '/api/v1/completions');
    if (completions.length !== 2) throw new Error(`${completions.length} completion requests`);
    const second = JSON.parse(completions[1].body);
    const sent = second.messages.map((m) => `${m.role}:${m.content.slice(0, 16)}`);
    if (second.messages.length !== 3 || second.messages[0].content !== 'A secret question' || second.messages[2].content !== 'And a follow-up') {
      throw new Error(`the follow-up did not carry the conversation: ${sent}`);
    }
    if (mine.some((r) => r.method === 'POST' && (r.path === '/api/v1/chats' || /\/messages$/.test(r.path)))) throw new Error('a chat or message was created');
    if (search() !== '?temporary=1' || new URL(page.url()).pathname !== '/') throw new Error(`moved to ${page.url()}`);
    if ((await page.$eval(sel.title, (e) => e.textContent.trim())) !== 'Temporary chat') throw new Error('title');
    if ((await chatCount(ann)) !== 0) throw new Error('a chat was saved');
    const listed = await page.$$eval('[data-testid="sidebar"] a[href^="/c/"]', (els) => els.length);
    if (listed) throw new Error('the temporary chat is listed');
    await axe(s, 'temporary-chat');
  });

  await s.step('stop, regenerate and delete work without a stored chat', async () => {
    const mark = requests.length;
    await send(s, 'A long answer please');
    await waitWords(s, 2, 5);
    await page.click(sel.stop);
    await waitFor(async () => (await replies(page))[2]?.status === 'cancelled', { what: 'cancelled', timeout: 10000 });
    if (!requests.slice(mark).some((r) => r.method === 'POST' && /^\/api\/v1\/runs\/[^/]+\/cancel$/.test(r.path))) throw new Error('stop did not cancel the run');
    await page.waitForSelector(sel.send, { visible: true });
    const old = (await replies(page))[2].id;
    await action(s, sel.ai, -1, 'message-regenerate');
    await waitReplies(s, 3);
    if ((await replies(page))[2].id === old) throw new Error('regenerate did not replace the answer');
    await action(s, sel.user, -1, 'message-delete');
    await page.waitForSelector('[data-testid="confirm-dialog-confirm"]', { visible: true });
    await page.click('[data-testid="confirm-dialog-confirm"]');
    await waitFor(async () => (await questions(page)).length === 2 && (await replies(page)).length === 2, { what: 'the question and its answer gone' });
    if ((await chatCount(ann)) !== 0) throw new Error('a chat was saved');
  });

  await s.step('leaving a temporary chat with messages asks first', async () => {
    await page.click('[data-testid="temporary-toggle"]');
    await page.waitForSelector('[data-testid="confirm-dialog-confirm"]', { visible: true });
    await page.keyboard.press('Escape');
    await waitFor(async () => !(await page.$('[data-testid="confirm-dialog-confirm"]')), { what: 'dialog closed' });
    if ((await questions(page)).length !== 2) throw new Error('cancel lost the chat');
    await page.click('[data-testid="temporary-toggle"]');
    await page.waitForSelector('[data-testid="confirm-dialog-confirm"]', { visible: true });
    await page.click('[data-testid="confirm-dialog-confirm"]');
    await waitFor(() => search() === '', { what: 'a plain new chat' });
    await page.waitForSelector('[data-testid="chat-empty"]', { visible: true });
    const hero = await page.$eval('[data-testid="chat-empty"] h1', (e) => e.textContent.trim());
    if (hero !== 'Ask anything') throw new Error(`hero: ${hero}`);
  });

  await s.step('after a reload a temporary chat is gone; the command palette starts one', async () => {
    await page.keyboard.down('Control');
    await page.keyboard.press('/');
    await page.keyboard.up('Control');
    await page.waitForSelector('[data-testid="command-palette"]', { visible: true });
    await page.keyboard.type('temporary');
    await page.keyboard.press('Enter');
    await waitFor(() => search() === '?temporary=1', { what: '?temporary=1' });
    await page.waitForSelector('[data-testid="temporary-notice"]', { visible: true });
    await send(s, 'Gone after a reload');
    await waitReplies(s, 1);
    await s.navigating(() => page.reload({ waitUntil: 'domcontentloaded' }));
    await page.waitForSelector('[data-testid="temporary-notice"]', { visible: true });
    if ((await page.$$(sel.user)).length) throw new Error('the temporary chat came back');
    if ((await chatCount(ann)) !== 0) throw new Error('a chat was saved');
    // (Switching to the phone viewport reloads the page, which ends a temporary chat: ask again at each size.)
    await shots(s, SHOTS, 'temporary-chat', {
      prepare: async () => {
        await page.waitForSelector('[data-testid="temporary-notice"]', { visible: true });
        await send(s, 'Shown at this size');
        await waitReplies(s, 1);
      },
    });
    await page.waitForSelector('[data-testid="temporary-notice"]', { visible: true });
    await send(s, 'Shown at this size');
    await waitReplies(s, 1);
    await noSidewaysScroll(s, 'temporary-chat');
    await signOut(s);
  });

  await s.step('CHAT-51: a temporary-only user gets temporary chats and never creates a stored one', async () => {
    const mark = requests.length;
    await signIn(s, tim);
    await page.waitForSelector('[data-testid="temporary-enforced"]', { visible: true });
    await page.waitForSelector('[data-testid="temporary-notice"]', { visible: true });
    if (await page.$('[data-testid="temporary-toggle"]')) throw new Error('the toggle is offered');
    await send(s, 'Only temporary for me');
    await waitReplies(s, 1);
    const mine = requests.slice(mark);
    if (!mine.some((r) => r.path === '/api/v1/completions')) throw new Error('not sent as a temporary completion');
    if (mine.some((r) => r.method === 'POST' && r.path === '/api/v1/chats')) throw new Error('tried to create a chat');
    // Even the plain new-chat address stays temporary.
    await s.goto('/', { waitFor: '[data-testid="temporary-notice"]' });
    if ((await chatCount(tim)) !== 0) throw new Error('a chat was saved');
    await shots(s, SHOTS, 'temporary-enforced');
    await waitPath(s, /^\/$/);
  });

  await finish(s);
} catch (err) {
  await finish(s, err);
}
