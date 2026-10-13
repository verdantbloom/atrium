// chat-thread e2e (1/5): new chat, streaming over the socket, auto title, stick-to-bottom and "jump to latest", stop,
// regenerate + sibling navigation (persisted), edit as a new branch, copy, delete, the model shown per reply.
import { launch, signIn, finish, waitFor, waitPath, shots, axe, noSidewaysScroll, apiToken, api, clickText } from '../lib.mjs';
import { SHOTS, sel, send, texts, replyText, wordCount, waitWords, aiState, waitReply, chatIdOf, action, siblingPos, makeHistory, seedChat, scrollOf, sleep } from './lib/thread.mjs';

const base = process.argv[2];
const s = await launch(base, { tag: 'chat-thread:thread', out: SHOTS });
const { page } = s;

try {
  const token = await apiToken(base);
  await s.browser.defaultBrowserContext().overridePermissions(s.BASE, ['clipboard-read', 'clipboard-write', 'clipboard-sanitized-write']);

  await s.step('sign in', () => signIn(s));

  await s.step('empty chat: centred composer, hero, model picker', async () => {
    await s.goto('/', { waitFor: sel.input });
    await page.waitForSelector('[data-testid="chat-empty"]', { visible: true });
    const hero = await page.$eval('[data-testid="chat-empty"] h1', (e) => e.textContent.trim());
    if (hero !== 'Ask anything') throw new Error(`hero: ${hero}`);
    const picker = await page.$eval('[data-testid="model-picker"]', (e) => e.innerText);
    if (!/mock/.test(picker)) throw new Error(`model picker shows ${picker}`);
    await shots(s, SHOTS, 'empty');
    await axe(s, 'empty');
    await noSidewaysScroll(s, 'empty');
  });

  let chatId;
  let firstAnswer;
  await s.step('send: the reply streams over the socket, the URL becomes /c/<id>', async () => {
    await send(s, 'How do I keep a chat fast with long histories?');
    await page.waitForSelector(sel.user, { visible: true });
    // While streaming: the stop button replaces send, and the answer grows.
    await page.waitForSelector(sel.stop, { visible: true });
    await waitFor(async () => (await aiState(s)).streaming, { what: 'streaming state' });
    await waitPath(s, /^\/c\/[0-9a-f-]{36}$/);
    chatId = chatIdOf(s);
    await waitReply(s, 1);
    firstAnswer = (await texts(s, sel.ai))[0];
    if (firstAnswer.length < 40) throw new Error(`short answer: ${firstAnswer}`);
    const model = await page.$eval('[data-testid="message-model"]', (e) => e.textContent.trim());
    if (model !== 'mock') throw new Error(`model label: ${model}`);
    await page.waitForSelector('[data-testid="composer-send"]', { visible: true });
  });

  await s.step('auto title: header, sidebar and document title follow chat:title', async () => {
    const q = 'How do I keep a chat fast with long histories?';
    await waitFor(async () => (await page.$eval(sel.title, (e) => e.textContent.trim())) === q, { what: 'title from the title task', timeout: 20000 });
    await page.waitForSelector(`a[href="/c/${chatId}"]`, { visible: true });
    await waitFor(async () => (await page.title()).startsWith(q), { what: 'document title' });
    const chat = await api(base, token, 'GET', `/api/v1/chats/${chatId}`);
    if (chat.title !== q) throw new Error(`stored title: ${chat.title}`);
    await shots(s, SHOTS, 'thread');
    await axe(s, 'thread');
    await noSidewaysScroll(s, 'thread');
  });

  await s.step('stop: the reply ends where it was, and the server keeps the partial answer', async () => {
    await send(s, 'Write a long story please');
    await page.waitForSelector(sel.stop, { visible: true });
    // Stop once part of the reply is on screen, however fast or slow it streams (the mock's full answer is 200 words).
    const seen = await waitWords(s, 1, 8);
    await page.click(sel.stop);
    await waitReply(s, 2, 15000);
    const partial = await replyText(s, 1);
    await sleep(800);
    const after = await replyText(s, 1);
    if (after !== partial) throw new Error('the answer kept growing after stop');
    const words = wordCount(partial);
    if (words < wordCount(seen) || words >= 200) throw new Error(`the stopped answer shows ${words} words (${wordCount(seen)} before stop)`);
    // The server keeps exactly what the page shows.
    const chat = await api(base, token, 'GET', `/api/v1/chats/${chatId}`);
    const stored = chat.chat.history.messages[chat.chat.history.currentId];
    if (!stored.done) throw new Error('stored answer is not done');
    const norm = (t) => t.replace(/\s+/g, ' ').trim();
    if (norm(stored.content || '') !== norm(partial)) {
      throw new Error(`stored partial (${wordCount(stored.content || '')} words) differs from the one shown (${words} words)`);
    }
  });

  await s.step('regenerate: a second answer, with 1/2 ⇄ 2/2 navigation', async () => {
    await action(s, sel.ai, -1, 'message-regenerate');
    await waitFor(async () => (await aiState(s)).streaming, { what: 'regenerating' });
    await waitReply(s, 2);
    if ((await siblingPos(s, sel.ai, -1)) !== '2/2') throw new Error(`position ${await siblingPos(s, sel.ai, -1)}`);
    const second = (await texts(s, sel.ai))[1];
    await action(s, sel.ai, -1, 'sibling-prev');
    await waitFor(async () => (await siblingPos(s, sel.ai, -1)) === '1/2', { what: '1/2' });
    const first = (await texts(s, sel.ai))[1];
    if (first === second) throw new Error('both versions show the same text');
    // The choice is saved: a reload shows the first answer again.
    await s.idle(800);
    await s.goto(`/c/${chatId}`, { waitFor: sel.ai });
    await waitFor(async () => (await siblingPos(s, sel.ai, -1)) === '1/2', { what: 'persisted branch 1/2' });
    await action(s, sel.ai, -1, 'sibling-next');
    await waitFor(async () => (await siblingPos(s, sel.ai, -1)) === '2/2', { what: '2/2' });
    await s.idle(800);
  });

  await s.step('edit a question: a new version and a new answer; the old branch stays', async () => {
    await action(s, sel.user, 0, 'message-edit');
    await page.waitForSelector('[data-testid="message-edit-form"] textarea', { visible: true });
    // (The phone viewport reloads the page: open the form again there.)
    const editOpen = async () => {
      if (!(await page.$('[data-testid="message-edit-form"]'))) {
        await page.waitForSelector(sel.user, { visible: true });
        await action(s, sel.user, 0, 'message-edit');
      }
      await page.waitForSelector('[data-testid="message-edit-form"] textarea', { visible: true });
    };
    await shots(s, SHOTS, 'edit', { prepare: editOpen });
    await editOpen();
    await axe(s, 'edit');
    // Escape cancels.
    await page.keyboard.press('Escape');
    await waitFor(async () => !(await page.$('[data-testid="message-edit-form"]')), { what: 'edit form closed' });
    await action(s, sel.user, 0, 'message-edit');
    const box = await page.waitForSelector('[data-testid="message-edit-form"] textarea', { visible: true });
    await box.click({ clickCount: 3 });
    await page.keyboard.down('Control');
    await page.keyboard.press('a');
    await page.keyboard.up('Control');
    await page.keyboard.type('An edited first question');
    await page.click('[data-testid="message-edit-send"]');
    await waitReply(s, 1);
    const users = await texts(s, sel.user);
    if (users.length !== 1 || !users[0].startsWith('An edited first question')) throw new Error(`users: ${users}`);
    if ((await siblingPos(s, sel.user, 0)) !== '2/2') throw new Error('edited question is not version 2/2');
    await action(s, sel.user, 0, 'sibling-prev');
    await waitFor(async () => (await texts(s, sel.user)).length === 2, { what: 'the original branch (two questions)' });
    const ais = await texts(s, sel.ai);
    if (ais[0] !== firstAnswer) throw new Error('the original first answer changed');
    await action(s, sel.user, 0, 'sibling-next');
    await waitFor(async () => (await texts(s, sel.user)).length === 1, { what: 'back to the edited branch' });
    await s.idle(800);
  });

  await s.step('copy puts the answer on the clipboard', async () => {
    const chat = await api(base, token, 'GET', `/api/v1/chats/${chatId}`);
    const answer = chat.chat.history.messages[chat.chat.history.currentId].content.trim();
    await action(s, sel.ai, -1, 'message-copy');
    await waitFor(async () => (await page.evaluate(() => navigator.clipboard.readText())) === answer, { what: 'clipboard text' });
    if (!(await texts(s, sel.ai)).at(-1).startsWith(answer.slice(0, 40))) throw new Error('copied text is not the answer on screen');
    await clickText(s, '[data-testid="toast"]', /Copied/);
  });

  await s.step('model per reply: answers name the model that wrote them', async () => {
    // The composer's searchable picker when it is there, else the thread's own menu.
    const option = '[data-testid="model-option"][data-model="mock-reasoner"], [data-testid="model-option-mock-reasoner"]';
    await page.click('[data-testid="model-picker"]');
    await page.waitForSelector(option, { visible: true });
    await page.click(option);
    await waitFor(async () => /mock-reasoner/.test(await page.$eval('[data-testid="model-picker"]', (e) => e.innerText)), { what: 'mock-reasoner picked' });
    await send(s, 'Think about it');
    await waitReply(s, 2);
    const labels = await page.$$eval('[data-testid="message-model"]', (els) => els.map((e) => e.textContent.trim()));
    if (labels.join(',') !== 'mock,mock-reasoner') throw new Error(`labels: ${labels}`);
    const chat = await api(base, token, 'GET', `/api/v1/chats/${chatId}`);
    if (chat.chat.history.messages[chat.chat.history.currentId].model !== 'mock-reasoner') throw new Error('stored model');
  });

  await s.step('delete an answer (confirmed) and a question', async () => {
    await action(s, sel.ai, -1, 'message-delete');
    const dialogOpen = async () => {
      if (!(await page.$('[data-testid="confirm-dialog-confirm"]'))) {
        await page.waitForSelector(sel.ai, { visible: true });
        await action(s, sel.ai, -1, 'message-delete');
      }
      await page.waitForSelector('[data-testid="confirm-dialog-confirm"]', { visible: true });
    };
    await dialogOpen();
    await shots(s, SHOTS, 'delete-dialog', { prepare: dialogOpen });
    await dialogOpen();
    await axe(s, 'delete-dialog');
    await page.click('[data-testid="confirm-dialog-confirm"]');
    await waitFor(async () => (await aiState(s)).n === 1, { what: 'answer removed' });
    await s.idle(600);
    let chat = await api(base, token, 'GET', `/api/v1/chats/${chatId}`);
    if (Object.values(chat.chat.history.messages).some((m) => m.model === 'mock-reasoner')) throw new Error('deleted answer still stored');
    // Deleting the question "Think about it" removes it (its answer is gone already).
    await action(s, sel.user, -1, 'message-delete');
    await page.waitForSelector('[data-testid="confirm-dialog-confirm"]', { visible: true });
    await page.click('[data-testid="confirm-dialog-confirm"]');
    await waitFor(async () => (await texts(s, sel.user)).length === 1, { what: 'question removed' });
    await s.idle(600);
    chat = await api(base, token, 'GET', `/api/v1/chats/${chatId}`);
    if (Object.values(chat.chat.history.messages).some((m) => m.content === 'Think about it')) throw new Error('deleted question still stored');
    // Cancel leaves everything as it was.
    await action(s, sel.ai, -1, 'message-delete');
    await page.waitForSelector('[role="dialog"]', { visible: true });
    await page.keyboard.press('Escape');
    await waitFor(async () => !(await page.$('[role="dialog"]')), { what: 'dialog closed' });
    if ((await aiState(s)).n !== 1) throw new Error('cancel deleted something');
  });

  await s.step('stick to the bottom while streaming; "jump to latest" after scrolling up', async () => {
    const id = await seedChat(base, token, { title: 'Scrolling', history: makeHistory(12, { answer: (i) => `Answer ${i}. `.repeat(30) }) });
    await s.goto(`/c/${id}`, { waitFor: sel.ai });
    await waitFor(async () => (await scrollOf(s)).gap < 4, { what: 'opened at the bottom' });
    await send(s, 'One more long answer please');
    await waitFor(async () => (await aiState(s)).streaming, { what: 'streaming' });
    // Pinned: the view follows the growing answer.
    for (let i = 0; i < 5; i++) {
      await sleep(300);
      const g = (await scrollOf(s)).gap;
      if (g > 90) throw new Error(`lost the bottom while streaming (gap ${g})`);
    }
    // Scroll up: the view stays put and offers a way back.
    const scrollUp = async () => {
      const box = await (await page.waitForSelector('[data-testid="chat-thread"]', { visible: true })).boundingBox();
      await page.mouse.move(box.x + box.width / 2, box.y + box.height / 2);
      await page.mouse.wheel({ deltaY: -1500 });
      await page.waitForSelector('[data-testid="thread-jump"]', { visible: true });
    };
    await scrollUp();
    const top = (await scrollOf(s)).top;
    await sleep(500);
    if ((await scrollOf(s)).top !== top) throw new Error('the view moved while the reader was scrolled up');
    await waitReply(s, 13);
    // (The phone viewport reloads the page: scroll up again there.)
    await shots(s, SHOTS, 'jump', { prepare: async () => (await page.$('[data-testid="thread-jump"]')) || scrollUp() });
    await scrollUp();
    await page.click('[data-testid="thread-jump"]');
    await waitFor(async () => (await scrollOf(s)).gap < 90, { what: 'back at the bottom' });
    await waitFor(async () => !(await page.$('[data-testid="thread-jump"]')), { what: 'jump button hidden' });
  });

  await s.step('Ctrl+Shift+O and the sidebar entry start a new chat', async () => {
    await page.keyboard.down('Control');
    await page.keyboard.down('Shift');
    await page.keyboard.press('KeyO');
    await page.keyboard.up('Shift');
    await page.keyboard.up('Control');
    await waitPath(s, /^\/$/);
    await page.waitForSelector('[data-testid="chat-empty"]', { visible: true });
  });
} catch (err) {
  await finish(s, err);
}
await finish(s);
