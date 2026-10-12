// chat-thread e2e (4/5): with the live connection down, replies stream over HTTP (SSE, contract/streaming.md §3);
// the chat is created and saved by the client, titled through the tasks endpoint, and reloads intact once the
// socket is back.
import { launch, signIn, finish, waitFor, waitPath, shots, axe, apiToken, api } from '../lib.mjs';
import { SHOTS, sel, send, texts, replyText, wordCount, waitWords, waitReply, chatIdOf } from './lib/thread.mjs';

const base = process.argv[2];
const s = await launch(base, { tag: 'chat-thread:sse', out: SHOTS });
const { page } = s;

try {
  const token = await apiToken(base);
  // A browser whose WebSocket never connects (a proxy that blocks upgrades, say). socket.io keeps retrying.
  const { identifier } = await page.evaluateOnNewDocument(() => {
    window.WebSocket = class {
      constructor() {
        this.readyState = 3;
        setTimeout(() => {
          this.onerror && this.onerror(new Event('error'));
          this.onclose && this.onclose({ code: 1006, reason: '' });
        }, 5);
      }
      send() {}
      close() {}
    };
  });

  // Direct-mode replies run the outlet filters through /api/chat/completed (socket mode gets them as events).
  const completed = [];
  page.on('response', (r) => {
    if (r.request().method() === 'POST' && new URL(r.url()).pathname === '/api/chat/completed') completed.push(r.status());
  });

  await s.step('sign in without a live connection', async () => {
    await signIn(s);
    const state = await page.$eval('[data-testid="socket-status"]', (e) => e.dataset.state);
    if (state === 'ok') throw new Error('the socket connected despite the stub');
  });

  let chatId;
  const question = 'Does this work without websockets?';
  await s.step('send: the reply streams over HTTP and the chat is created and saved', async () => {
    await s.goto('/', { waitFor: sel.input });
    await send(s, question);
    await page.waitForSelector('[data-streaming="true"]');
    await waitPath(s, /^\/c\/[0-9a-f-]{36}$/);
    chatId = chatIdOf(s);
    await page.waitForSelector('[data-testid="direct-notice"]', { visible: true });
    await waitReply(s, 1);
    const shown = (await texts(s, sel.ai))[0];
    const chat = await api(base, token, 'GET', `/api/v1/chats/${chatId}`);
    const msgs = Object.values(chat.chat.history.messages);
    const answer = msgs.find((m) => m.role === 'assistant');
    if (msgs.length !== 2 || !answer.done || answer.content.length < 20) throw new Error(`stored: ${JSON.stringify(msgs).slice(0, 300)}`);
    if (!shown.startsWith(answer.content.slice(0, 60))) throw new Error('stored answer differs from the one on screen');
    await waitFor(() => completed.length === 1, { what: 'the outlet hook (/api/chat/completed)' });
    if (completed[0] !== 200) throw new Error(`/api/chat/completed answered ${completed[0]}`);
  });

  await s.step('the title comes from the title task', async () => {
    await waitFor(async () => (await page.$eval(sel.title, (e) => e.textContent.trim())) === question, { what: 'title', timeout: 30000 });
    await waitFor(async () => (await api(base, token, 'GET', `/api/v1/chats/${chatId}`)).title === question, { what: 'stored title' });
  });

  await s.step('a second turn is saved too', async () => {
    await send(s, 'And a second question');
    await waitReply(s, 2);
    await waitFor(async () => Object.keys((await api(base, token, 'GET', `/api/v1/chats/${chatId}`)).chat.history.messages).length === 4, { what: '4 stored messages' });
    await shots(s, SHOTS, 'sse');
    await axe(s, 'sse');
  });

  await s.step('stop ends an HTTP-streamed reply and keeps what arrived', async () => {
    await waitFor(async () => (await page.$$(sel.ai)).length === 2, { what: 'thread after the screenshots' });
    await send(s, 'A long one to stop');
    await page.waitForSelector(sel.stop, { visible: true });
    await waitWords(s, 2, 7);
    // Stopping aborts the streaming request on purpose: that cancelled request is expected.
    await s.navigating(async () => {
      await page.click(sel.stop);
      await waitReply(s, 3, 15000);
    });
    // The client saves the reply itself in this mode: the stored partial is exactly what the page shows.
    const norm = (t) => t.replace(/\s+/g, ' ').trim();
    await waitFor(
      async () => {
        const partial = norm(await replyText(s, 2));
        const chat = await api(base, token, 'GET', `/api/v1/chats/${chatId}`);
        const m = chat.chat.history.messages[chat.chat.history.currentId];
        return m.role === 'assistant' && m.done && wordCount(partial) >= 7 && wordCount(partial) < 200 && norm(m.content) === partial;
      },
      { what: 'the partial answer saved' },
    );
  });

  await s.step('with the socket back, the chat reloads from the server unchanged', async () => {
    const before = await texts(s, sel.ai);
    await page.removeScriptToEvaluateOnNewDocument(identifier);
    await s.goto(`/c/${chatId}`, { waitFor: sel.ai });
    await waitFor(async () => (await page.$eval('[data-testid="socket-status"]', (e) => e.dataset.state)) === 'ok', { what: 'socket connected' });
    await waitFor(async () => (await texts(s, sel.ai)).length === 3, { what: 'three answers' });
    const after = await texts(s, sel.ai);
    for (let i = 0; i < 3; i++) if (after[i].slice(0, 80) !== before[i].slice(0, 80)) throw new Error(`answer ${i} differs after reload`);
    // And the next reply goes over the socket again.
    await send(s, 'Now over the socket');
    await waitReply(s, 4);
    if (await page.$('[data-testid="direct-notice"]')) throw new Error('still in HTTP mode');
  });
} catch (err) {
  await finish(s, err);
}
await finish(s);
