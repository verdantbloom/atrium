// chat-thread e2e (2/5): temporary chats: the toggle, streaming without saving, stop/regenerate/delete in a chat the
// server never stores, leaving one (confirmed), and the command palette entry.
import { launch, signIn, finish, waitFor, waitPath, shots, axe, noSidewaysScroll, apiToken, api } from '../lib.mjs';
import { SHOTS, sel, send, texts, aiState, waitReply, action, siblingPos } from './lib/thread.mjs';

const base = process.argv[2];
const s = await launch(base, { tag: 'chat-thread:temporary', out: SHOTS });
const { page } = s;
const search = () => new URL(page.url()).search;

try {
  const token = await apiToken(base);
  const chatCount = async () => (await api(base, token, 'GET', '/api/v1/chats/?page=1&include_pinned=true&include_folders=true')).length;
  let before;

  await s.step('sign in', () => signIn(s));

  await s.step('the toggle starts a temporary chat', async () => {
    before = await chatCount();
    await s.goto('/', { waitFor: sel.input });
    await page.click('[data-testid="temporary-toggle"]');
    await waitFor(() => search() === '?temporary=1', { what: '?temporary=1' });
    await page.waitForSelector('[data-testid="temporary-notice"]', { visible: true });
    const pressed = await page.$eval('[data-testid="temporary-toggle"]', (e) => e.getAttribute('aria-pressed'));
    if (pressed !== 'true') throw new Error(`aria-pressed=${pressed}`);
    await shots(s, SHOTS, 'temporary-empty');
    await axe(s, 'temporary-empty');
  });

  await s.step('a temporary chat streams but is never saved', async () => {
    await send(s, 'This stays between us');
    await waitReply(s, 1);
    await send(s, 'And a follow-up question');
    await waitReply(s, 2);
    if (search() !== '?temporary=1' || new URL(page.url()).pathname !== '/') throw new Error(`moved to ${page.url()}`);
    const title = await page.$eval(sel.title, (e) => e.textContent.trim());
    if (title !== 'Temporary chat') throw new Error(`title: ${title}`);
    await waitFor(async () => (await page.title()).startsWith('Temporary chat'), { what: 'document title' });
    if ((await chatCount()) !== before) throw new Error('a chat was saved');
    // The phone viewport reloads the page, which ends a temporary chat: have a short one there for the picture.
    await shots(s, SHOTS, 'temporary-chat', {
      prepare: async (size) => {
        if (size !== '390') return;
        await send(s, 'A quick one on the phone');
        await waitReply(s, 1);
      },
    });
  });

  // The phone screenshot reloaded the page: a temporary chat is gone after a reload, by design.
  await s.step('after a reload the temporary chat is gone (it was never stored)', async () => {
    await page.waitForSelector('[data-testid="temporary-notice"]', { visible: true });
    if ((await page.$$(sel.user)).length) throw new Error('messages survived a reload');
  });

  await s.step('stop, regenerate and delete work without a saved chat', async () => {
    await send(s, 'Tell me a long story');
    await page.waitForSelector(sel.stop, { visible: true });
    await waitFor(async () => ((await texts(s, sel.ai))[0] || '').split(/\s+/).length > 6, { what: 'some words' });
    await page.click(sel.stop);
    await waitReply(s, 1, 15000);
    await action(s, sel.ai, -1, 'message-regenerate');
    await waitFor(async () => (await aiState(s)).streaming, { what: 'regenerating' });
    await waitReply(s, 1);
    if ((await siblingPos(s, sel.ai, -1)) !== '2/2') throw new Error('no second answer');
    await action(s, sel.ai, -1, 'message-delete');
    await page.waitForSelector('[data-testid="confirm-dialog-confirm"]', { visible: true });
    await page.click('[data-testid="confirm-dialog-confirm"]');
    await waitFor(async () => (await siblingPos(s, sel.ai, -1)) === null, { what: 'one answer left' });
    if ((await chatCount()) !== before) throw new Error('a chat was saved');
    await axe(s, 'temporary-chat');
    await noSidewaysScroll(s, 'temporary-chat');
  });

  await s.step('leaving a temporary chat with messages asks first', async () => {
    await page.click('[data-testid="temporary-toggle"]');
    await page.waitForSelector('[data-testid="confirm-dialog-confirm"]', { visible: true });
    await page.keyboard.press('Escape');
    await waitFor(async () => !(await page.$('[data-testid="confirm-dialog-confirm"]')), { what: 'dialog closed' });
    if ((await page.$$(sel.user)).length !== 1) throw new Error('cancel lost the chat');
    await page.click('[data-testid="temporary-toggle"]');
    await page.waitForSelector('[data-testid="confirm-dialog-confirm"]', { visible: true });
    await page.click('[data-testid="confirm-dialog-confirm"]');
    await waitFor(() => search() === '', { what: 'plain new chat' });
    await page.waitForSelector('[data-testid="chat-empty"]', { visible: true });
    const hero = await page.$eval('[data-testid="chat-empty"] h1', (e) => e.textContent.trim());
    if (hero !== 'Ask anything') throw new Error(`hero: ${hero}`);
  });

  await s.step('the command palette offers a new temporary chat', async () => {
    await page.keyboard.down('Control');
    await page.keyboard.press('/');
    await page.keyboard.up('Control');
    await page.waitForSelector('[data-testid="command-palette"]', { visible: true });
    await page.keyboard.type('temporary');
    await page.keyboard.press('Enter');
    await waitPath(s, /^\/$/);
    await waitFor(() => search() === '?temporary=1', { what: '?temporary=1' });
    await page.waitForSelector('[data-testid="temporary-notice"]', { visible: true });
    if ((await chatCount()) !== before) throw new Error('a chat was saved');
  });
} catch (err) {
  await finish(s, err);
}
await finish(s);
