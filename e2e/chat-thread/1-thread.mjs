// chat-thread e2e (1/5): a conversation on the run stream (spec/streaming.md, features/runs.md, features/chats.md).
// New chat, the reply streamed in the send response (RUN-1, RUN-4), the generated title (RUN-29), stop with the text
// kept (RUN-8), continue (RUN-17), regenerate with versions remembered on the server (RUN-15, CHAT-26, CHAT-27), a
// question edited as a new version (RUN-47) and messages fixed in place (CHAT-30, CHAT-31), copy, usage, delete
// (CHAT-33, CHAT-34), following the reply at the bottom and "jump to latest", the new-chat shortcut.
// Runs with a slower mock (1-thread.env) so stop and scrolling happen mid-stream.
//
//   MOCK_LLM_ARGS="--latency-ms 25" scripts/backend.sh 22420 start && node e2e/chat-thread/1-thread.mjs http://127.0.0.1:22420
import { axe, finish, launch, noSidewaysScroll, seeder, shots, signIn, waitFor, waitPath } from '../lib.mjs';
import { SHOTS, action, chatIdOf, questions, replies, scrollOf, sel, send, siblingPos, sleep, waitReplies, waitWords, words } from './lib/thread.mjs';

const s = await launch(process.argv[2], { tag: 'chat-thread:thread', out: SHOTS });
const { page } = s;
const requests = [];
page.on('request', (r) => requests.push({ method: r.method(), path: new URL(r.url()).pathname, accept: r.headers().accept || '', at: Date.now() }));

try {
  const seed = await seeder(s.BASE);
  await seed.shareModels();
  await seed.settings('tasks', { tagsEnabled: false, followUpsEnabled: false });
  const ann = await seed.user({ name: 'Ann Lee' });
  await s.browser.defaultBrowserContext().overridePermissions(s.BASE, ['clipboard-read', 'clipboard-write', 'clipboard-sanitized-write']);
  const thread = async (chatId) => seed.call('GET', `/api/v1/chats/${chatId}/thread`, undefined, ann);
  let chatId;

  await s.step('sign in: the new chat page with the centred composer', async () => {
    await signIn(s, ann);
    await page.waitForSelector('[data-testid="chat-empty"]', { visible: true });
    const hero = await page.$eval('[data-testid="chat-empty"] h1', (e) => e.textContent.trim());
    if (hero !== 'Ask anything') throw new Error(`hero: ${hero}`);
    const picker = await page.$eval('[data-testid="model-picker"]', (e) => e.innerText);
    if (!/mock/.test(picker)) throw new Error(`model picker shows ${picker}`);
    await page.waitForSelector('[data-testid="chat-suggestion"]', { visible: true });
    await shots(s, SHOTS, 'chat-empty');
    await axe(s, 'chat-empty');
    await noSidewaysScroll(s, 'chat-empty');
  });

  await s.step('RUN-1/RUN-4: send streams the reply in the send response; the chat gets its URL', async () => {
    const t0 = Date.now();
    await send(s, 'How do lighthouses keep their lamps turning?');
    await page.waitForSelector(sel.user, { visible: true });
    await page.waitForSelector(sel.stop, { visible: true });
    await waitPath(s, /^\/c\/[0-9a-f-]{36}$/);
    chatId = chatIdOf(page);
    const a = await waitWords(s, 0, 3);
    await waitFor(async () => words((await replies(page))[0].text) > words(a), { what: 'the text grows' });
    if ((await replies(page))[0].status !== 'streaming') throw new Error('the reply is not marked as being written');
    await waitReplies(s, 1);
    const sent = requests.find((r) => r.at >= t0 && r.method === 'POST' && r.path === `/api/v1/chats/${chatId}/messages`);
    if (!sent?.accept.includes('text/event-stream')) throw new Error(`the send was not an event stream request: ${JSON.stringify(sent)}`);
    const shown = (await replies(page))[0];
    const stored = (await thread(chatId)).items.at(-1);
    if (stored.status !== 'completed' || shown.status !== 'completed') throw new Error(`status ${stored.status}/${shown.status}`);
    if (words(stored.content) !== words(shown.text)) throw new Error(`stored ${words(stored.content)} words, shown ${words(shown.text)}`);
    if (shown.model !== 'mock') throw new Error(`model label: ${shown.model}`);
  });

  await s.step('RUN-29: the generated title reaches the header, the sidebar and the document title', async () => {
    const q = 'How do lighthouses keep their lamps turning?';
    await waitFor(async () => (await page.$eval(sel.title, (e) => e.textContent.trim())).length > 0 && (await page.$eval(sel.title, (e) => e.textContent.trim())) !== 'New chat', {
      what: 'a title in the header',
      timeout: 20000,
    });
    const title = await page.$eval(sel.title, (e) => e.textContent.trim());
    const chat = await seed.call('GET', `/api/v1/chats/${chatId}`, undefined, ann);
    if (chat.title !== title) throw new Error(`header ${title}, stored ${chat.title}`);
    if (!q.startsWith(title.slice(0, 10)) && title.length < 3) throw new Error(`title ${title}`);
    await page.waitForSelector(`[data-testid="sidebar"] a[href="/c/${chatId}"]`, { visible: true });
    await waitFor(async () => (await page.title()).startsWith(title), { what: 'document title' });
    await s.idle();
    await shots(s, SHOTS, 'chat-thread');
    await axe(s, 'chat-thread');
    await noSidewaysScroll(s, 'chat-thread');
  });

  let stoppedText;
  await s.step('RUN-8: stop ends the reply where it was and the server keeps that text', async () => {
    await send(s, 'Tell me a long story about the keeper');
    await page.waitForSelector(sel.stop, { visible: true });
    const seen = await waitWords(s, 1, 8);
    await page.click(sel.stop);
    await waitFor(async () => (await replies(page))[1]?.status === 'cancelled', { what: 'reply cancelled', timeout: 10000 });
    await page.waitForSelector(sel.send, { visible: true });
    stoppedText = (await replies(page))[1].text;
    await sleep(600);
    if ((await replies(page))[1].text !== stoppedText) throw new Error('the reply kept growing after stop');
    if (words(stoppedText) < words(seen) || words(stoppedText) >= 200) throw new Error(`stopped reply has ${words(stoppedText)} words`);
    const state = await page.$$eval('[data-testid="message-state"]', (els) => els.map((e) => e.textContent.trim()));
    if (!state.includes('stopped')) throw new Error(`state labels: ${state}`);
    const stored = (await thread(chatId)).items.at(-1);
    if (stored.status !== 'cancelled' || stored.finishReason !== 'cancelled') throw new Error(`stored ${stored.status}/${stored.finishReason}`);
    if (words(stored.content) !== words(stoppedText)) throw new Error(`stored ${words(stored.content)} words, shown ${words(stoppedText)}`);
  });

  await s.step('RUN-17: continue writes more of the same reply', async () => {
    const before = (await replies(page))[1];
    await action(s, sel.ai, 1, 'message-continue');
    await page.waitForSelector(sel.stop, { visible: true });
    await waitReplies(s, 2);
    const after = (await replies(page))[1];
    if (after.id !== before.id) throw new Error('continue made a new message');
    if (words(after.text) <= words(before.text)) throw new Error('nothing was added');
    const stored = (await thread(chatId)).items.at(-1);
    if (stored.id !== before.id || !stored.content.replace(/\s+/g, ' ').startsWith(stoppedText.replace(/\s+/g, ' ').slice(0, 40))) {
      throw new Error('the continued reply does not start with the old text');
    }
  });

  await s.step('RUN-15/CHAT-26/CHAT-27: regenerate adds a version; the chosen version is remembered', async () => {
    const old = (await replies(page))[1].id;
    await action(s, sel.ai, 1, 'message-regenerate');
    await page.waitForSelector(sel.stop, { visible: true });
    await waitReplies(s, 2);
    const fresh = (await replies(page))[1].id;
    if (fresh === old) throw new Error('no new version');
    if ((await siblingPos(s, sel.ai, 1)) !== '2/2') throw new Error(`position ${await siblingPos(s, sel.ai, 1)}`);
    const items = (await thread(chatId)).items;
    if (JSON.stringify(items.at(-1).siblingIds) !== JSON.stringify([old, fresh])) throw new Error(`siblingIds ${items.at(-1).siblingIds}`);
    await action(s, sel.ai, 1, 'sibling-prev');
    await waitFor(async () => (await siblingPos(s, sel.ai, 1)) === '1/2' && (await replies(page))[1].id === old, { what: 'version 1/2' });
    await waitFor(async () => (await seed.call('GET', `/api/v1/chats/${chatId}`, undefined, ann)).activeLeafId === old, { what: 'activeLeafId saved' });
    await s.navigating(() => page.reload({ waitUntil: 'domcontentloaded' }));
    await waitFor(async () => (await siblingPos(s, sel.ai, 1)) === '1/2', { what: 'remembered after a reload' });
    await action(s, sel.ai, 1, 'sibling-next');
    await waitFor(async () => (await replies(page))[1]?.id === fresh, { what: 'back to 2/2' });
    await s.idle();
  });

  await s.step('RUN-47: an edited question is a new version with a new answer; the old branch stays', async () => {
    // The second question (its parent is an answer that already has it as a child: an edit, which needs chat.edit).
    const original = await questions(page);
    await action(s, sel.user, 1, 'message-edit');
    await page.waitForSelector('[data-testid="message-edit-form"] textarea', { visible: true });
    await shots(s, SHOTS, 'chat-edit', {
      prepare: async () => {
        if (!(await page.$('[data-testid="message-edit-form"]'))) {
          await page.waitForSelector(sel.user, { visible: true });
          await action(s, sel.user, 1, 'message-edit');
        }
        await page.waitForSelector('[data-testid="message-edit-form"] textarea', { visible: true });
      },
    });
    if (!(await page.$('[data-testid="message-edit-form"]'))) await action(s, sel.user, 1, 'message-edit');
    await axe(s, 'chat-edit');
    await page.keyboard.press('Escape');
    await waitFor(async () => !(await page.$('[data-testid="message-edit-form"]')), { what: 'Escape closes the form' });
    await action(s, sel.user, 1, 'message-edit');
    await page.waitForSelector('[data-testid="message-edit-form"] textarea', { visible: true });
    await page.keyboard.down('Control');
    await page.keyboard.press('a');
    await page.keyboard.up('Control');
    await page.keyboard.type('Tell me a short story instead');
    await page.click('[data-testid="message-edit-send"]');
    await waitFor(async () => (await questions(page))[1] === 'Tell me a short story instead', { what: 'the new version' });
    await waitReplies(s, 2);
    if ((await siblingPos(s, sel.user, 1)) !== '2/2') throw new Error(`the edited question is version ${await siblingPos(s, sel.user, 1)}`);
    const items = (await thread(chatId)).items;
    if (items[2].siblingIds.length !== 2 || items[2].parentId !== items[1].id) throw new Error('the server has no second version under the same answer');
    await action(s, sel.user, 1, 'sibling-prev');
    await waitFor(async () => JSON.stringify(await questions(page)) === JSON.stringify(original), { what: 'the original branch' });
    await action(s, sel.user, 1, 'sibling-next');
    await waitFor(async () => (await questions(page))[1] === 'Tell me a short story instead', { what: 'the edited branch again' });
    await s.idle();
  });

  // BACKEND-GAP ar-chat-1: atrium-server refuses `parentId: null` once the chat has messages (runs.md rule 2), so the
  // first question cannot get a new version (chats.md rule 16 says it can: several roots). Re-enable when fixed.
  const BACKEND_GAP_AR_CHAT_1 = true;
  if (!BACKEND_GAP_AR_CHAT_1) {
    await s.step('a new version of the first question', async () => {
      await action(s, sel.user, 0, 'message-edit');
      await page.waitForSelector('[data-testid="message-edit-form"] textarea', { visible: true });
      await page.keyboard.down('Control');
      await page.keyboard.press('a');
      await page.keyboard.up('Control');
      await page.keyboard.type('How are lighthouse lenses made?');
      await page.click('[data-testid="message-edit-send"]');
      await waitFor(async () => (await questions(page)).length === 1, { what: 'the new root' });
      await waitReplies(s, 1);
      if ((await siblingPos(s, sel.user, 0)) !== '2/2') throw new Error('the edited first question is not version 2/2');
      await action(s, sel.user, 0, 'sibling-prev');
      await waitFor(async () => (await questions(page)).length === 2, { what: 'the original branch' });
      await action(s, sel.user, 0, 'sibling-next');
      await waitFor(async () => (await questions(page)).length === 1, { what: 'the new root again' });
    });
  } else {
    console.error(`[${s.tag}] skipped: "a new version of the first question" (BACKEND-GAP ar-chat-1)`);
  }

  await s.step('CHAT-30/CHAT-31: fix a question and an answer in place (no new reply)', async () => {
    const before = await replies(page);
    await action(s, sel.user, 0, 'message-edit');
    await page.waitForSelector('[data-testid="message-edit-form"] textarea', { visible: true });
    await page.keyboard.down('Control');
    await page.keyboard.press('a');
    await page.keyboard.up('Control');
    await page.keyboard.type('How are lighthouse lenses ground?');
    await page.click('[data-testid="message-edit-save"]');
    await waitFor(async () => (await questions(page))[0] === 'How are lighthouse lenses ground?', { what: 'the question fixed' });
    await page.waitForSelector(`${sel.user} [data-testid="message-edited"]`, { visible: true });
    await action(s, sel.ai, 0, 'message-edit');
    await page.waitForSelector('[data-testid="message-edit-form"] textarea', { visible: true });
    await page.keyboard.down('Control');
    await page.keyboard.press('a');
    await page.keyboard.up('Control');
    await page.keyboard.type('Fresnel lenses are cut in **rings**.');
    await page.click('[data-testid="message-edit-save"]');
    await waitFor(async () => (await replies(page))[0].text === 'Fresnel lenses are cut in rings.', { what: 'the answer fixed' });
    const after = await replies(page);
    if (after.length !== before.length || after[0].id !== before[0].id) throw new Error('editing in place made a new reply');
    const items = (await thread(chatId)).items;
    if (items[0].content !== 'How are lighthouse lenses ground?' || !items[0].edited) throw new Error(`stored question ${JSON.stringify(items[0].content)}`);
    if (items[1].content !== 'Fresnel lenses are cut in **rings**.' || !items[1].edited) throw new Error(`stored answer ${JSON.stringify(items[1].content)}`);
    if (!(await page.$(`${sel.ai} strong`))) throw new Error('the edited answer is not rendered as markdown');
  });

  await s.step('copy and usage', async () => {
    await action(s, sel.ai, 0, 'message-copy');
    await waitFor(async () => (await page.evaluate(() => navigator.clipboard.readText())) === 'Fresnel lenses are cut in **rings**.', { what: 'clipboard' });
    await action(s, sel.ai, 0, 'message-usage');
    await page.waitForSelector('[data-testid="usage-details"]', { visible: true });
    const usage = await page.$eval('[data-testid="usage-details"]', (e) => e.innerText);
    if (!/Input tokens/.test(usage) || !/Output tokens/.test(usage)) throw new Error(`usage: ${usage}`);
    await page.keyboard.press('Escape');
    await waitFor(async () => !(await page.$('[data-testid="usage-details"]')), { what: 'usage closed' });
  });

  await s.step('CHAT-34/CHAT-33: delete an answer, then a question with its answer (confirmed)', async () => {
    await send(s, 'And who keeps them clean?');
    await waitReplies(s, 3);
    await send(s, 'Thanks, one more thing');
    await waitReplies(s, 4);
    // The last answer: its question becomes the end of the branch. Escape cancels first.
    await action(s, sel.ai, -1, 'message-delete');
    await page.waitForSelector('[role="dialog"]', { visible: true });
    await page.keyboard.press('Escape');
    await waitFor(async () => !(await page.$('[role="dialog"]')), { what: 'cancel closes the dialog' });
    if ((await replies(page)).length !== 4) throw new Error('cancel deleted something');
    await action(s, sel.ai, -1, 'message-delete');
    await page.waitForSelector('[role="dialog"]', { visible: true });
    await page.click('[data-testid="confirm-dialog-confirm"]');
    await waitFor(async () => (await replies(page)).length === 3 && (await questions(page)).length === 4, { what: 'the answer gone' });
    // The third question goes with its answer; the last question moves up to the answer before it.
    await action(s, sel.user, 2, 'message-delete');
    await page.waitForSelector('[role="dialog"]', { visible: true });
    await page.click('[data-testid="confirm-dialog-confirm"]');
    const expected = ['How are lighthouse lenses ground?', 'Tell me a short story instead', 'Thanks, one more thing'];
    await waitFor(async () => JSON.stringify(await questions(page)) === JSON.stringify(expected), { what: 'question and answer gone' });
    const items = (await thread(chatId)).items;
    if (items.map((m) => m.role).join(',') !== 'user,assistant,user,assistant,user') throw new Error(`stored branch: ${items.map((m) => m.role)}`);
    if (items[4].content !== 'Thanks, one more thing' || items[4].parentId !== items[3].id) throw new Error('the last question did not move up');
  });

  await s.step('the view follows the reply; scrolling up shows "jump to latest"', async () => {
    for (const q of ['First filler question', 'Second filler question']) {
      const n = (await replies(page)).length;
      await send(s, q);
      await waitReplies(s, n + 1);
    }
    await send(s, 'A last long answer please');
    await waitWords(s, -1, 5);
    await waitFor(async () => (await scrollOf(page)).gap < 80, { what: 'pinned to the bottom while streaming' });
    await page.hover('[data-testid="chat-thread"]');
    await page.mouse.wheel({ deltaY: -2000 });
    await page.waitForSelector('[data-testid="thread-jump"]', { visible: true });
    const away = await scrollOf(page);
    await sleep(700);
    const still = await scrollOf(page);
    if (Math.abs(still.top - away.top) > 4) throw new Error('the view moved while the reader scrolled up');
    await page.click('[data-testid="thread-jump"]');
    await waitFor(async () => (await scrollOf(page)).gap < 80, { what: 'back at the bottom' });
    await waitReplies(s, (await replies(page)).length);
  });

  await s.step('Ctrl+Shift+O starts a new chat', async () => {
    await page.click(sel.input);
    await page.keyboard.down('Control');
    await page.keyboard.down('Shift');
    await page.keyboard.press('KeyO');
    await page.keyboard.up('Shift');
    await page.keyboard.up('Control');
    await waitPath(s, /^\/$/);
    await page.waitForSelector('[data-testid="chat-empty"]', { visible: true });
  });

  await finish(s);
} catch (err) {
  await finish(s, err);
}
