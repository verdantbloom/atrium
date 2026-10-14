// chat-thread e2e (5/5): what a user may not do, and chats that are not there. No models yet (the composer says so);
// someone else's chat and a missing one are "Chat unavailable" (CHAT-4); without chat.edit, chat.delete_message,
// chat.regenerate, chat.continue and chat.temporary those controls are gone (permissions.md §3); an archived chat
// refuses new messages and the text goes back into the composer (RUN-35, chats.archived); a chat deleted elsewhere
// while it is open says so (CHAT-37, chat.deleted).
import { axe, finish, launch, seeder, shots, signIn, waitFor } from '../lib.mjs';
import { SHOTS, action, hasAction, replies, sel, send, waitReplies } from './lib/thread.mjs';

const s = await launch(process.argv[2], { tag: 'chat-thread:access', out: SHOTS });
const { page } = s;

try {
  const seed = await seeder(s.BASE);
  await seed.settings('tasks', { tagsEnabled: false, followUpsEnabled: false });
  const uma = await seed.user({ name: 'Uma Limited' });

  await s.step('no models yet: the empty chat says so and the composer is off', async () => {
    await signIn(s, uma);
    await page.waitForSelector('[data-testid="no-models"]', { visible: true });
    const text = await page.$eval('[data-testid="no-models"]', (e) => e.textContent);
    if (!/Ask an administrator/.test(text)) throw new Error(`notice: ${text}`);
    if (!(await page.$(`${sel.input}[disabled]`))) throw new Error('the composer is not disabled');
    await shots(s, SHOTS, 'chat-no-models');
    await axe(s, 'chat-no-models');
  });

  await s.step("CHAT-4: someone else's chat and a missing chat are unavailable", async () => {
    await seed.shareModels();
    const admins = await seed.chat({ title: 'Admin only', message: 'Private notes' });
    s.expectHttp(404, /^\/api\/v1\/chats\/[^/]+(\/thread)?$/, 'GET');
    s.expectRealtimeError('not_found');
    await s.goto(`/c/${admins.id}`, { waitFor: '[data-testid="chat-unavailable"]' });
    const body = () => page.$eval('[data-testid="chat-unavailable"]', (e) => e.innerText);
    await waitFor(async () => /doesn't exist, or you don't have access/.test(await body()), { what: 'why it is unavailable' });
    if (/Private notes/.test(await body())) throw new Error('the page shows the chat');
    await shots(s, SHOTS, 'chat-unavailable', { prepare: () => page.waitForSelector('[data-testid="chat-unavailable"]', { visible: true }) });
    await axe(s, 'chat-unavailable');
    await s.goto('/c/01a10000-0000-7000-8000-000000000000', { waitFor: '[data-testid="chat-unavailable"]' });
    await page.click('[data-testid="chat-thread-new"]');
    await page.waitForSelector('[data-testid="chat-empty"]', { visible: true });
  });

  let chatId;
  await s.step('without the rights, edit, delete, regenerate, continue and temporary are gone', async () => {
    await seed.call('PATCH', '/api/v1/permissions/defaults', {
      permissions: { 'chat.edit': false, 'chat.delete_message': false, 'chat.regenerate': false, 'chat.continue': false, 'chat.temporary': false },
    });
    await s.navigating(() => page.reload({ waitUntil: 'domcontentloaded' }));
    await page.waitForSelector('[data-testid="chat-empty"]', { visible: true });
    if (await page.$('[data-testid="temporary-toggle"]')) throw new Error('the temporary toggle is offered');
    await send(s, 'A question I may not change');
    await waitReplies(s, 1);
    const m = /^\/c\/([^/?#]+)/.exec(new URL(page.url()).pathname);
    chatId = m[1];
    for (const id of ['message-edit', 'message-delete']) if (await hasAction(s, sel.user, 0, id)) throw new Error(`the question offers ${id}`);
    for (const id of ['message-edit', 'message-delete', 'message-regenerate', 'message-continue']) {
      if (await hasAction(s, sel.ai, 0, id)) throw new Error(`the answer offers ${id}`);
    }
    if (!(await hasAction(s, sel.ai, 0, 'message-copy'))) throw new Error('copy is gone too');
    await page.keyboard.down('Control');
    await page.keyboard.press('/');
    await page.keyboard.up('Control');
    await page.waitForSelector('[data-testid="command-palette"]', { visible: true });
    await page.keyboard.type('temporary');
    const offered = await page.$eval('[data-testid="command-palette"]', (e) => e.innerText);
    if (/New temporary chat/.test(offered)) throw new Error('the palette offers a temporary chat');
    await page.keyboard.press('Escape');
  });

  await s.step('RUN-35: an archived chat refuses new messages; the text goes back into the composer', async () => {
    await seed.call('PATCH', `/api/v1/chats/${chatId}`, { archived: true }, uma);
    s.expectHttp(409, /^\/api\/v1\/chats\/[^/]+\/messages$/, 'POST');
    await send(s, 'Is anyone there?');
    await page.waitForSelector('[data-testid="thread-problem"][data-code="chats.archived"]', { visible: true });
    const text = await page.$eval('[data-testid="thread-problem"]', (e) => e.innerText);
    if (!/archived/.test(text)) throw new Error(`problem: ${text}`);
    await waitFor(async () => (await page.$eval(sel.input, (e) => e.value)) === 'Is anyone there?', { what: 'the text back in the composer' });
    if ((await replies(page)).length !== 1) throw new Error('a reply appeared');
    const qs = await page.$$eval('[data-testid="message-user-text"]', (els) => els.length);
    if (qs !== 1) throw new Error('the refused question stays in the thread');
  });

  await s.step('CHAT-37: a chat deleted elsewhere while it is open says so', async () => {
    s.expectRealtimeError('not_found');
    await seed.call('DELETE', `/api/v1/chats/${chatId}`, undefined, uma);
    await page.waitForSelector('[data-testid="chat-unavailable"]', { visible: true, timeout: 15000 });
    await waitFor(async () => /was deleted/.test(await page.$eval('[data-testid="chat-unavailable"]', (e) => e.innerText)), { what: '"This chat was deleted"' });
  });

  await finish(s);
} catch (err) {
  await finish(s, err);
}
