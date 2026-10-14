// Foundation e2e (3/4): the realtime client (spec/realtime.md) in the shell. The `ready` frame and the automatic
// topics, events received on the user topic (a rename elsewhere updates the sidebar), subscribing to `chat:<id>`,
// a run started from another device streaming into the open chat over that topic, a refused topic, and a server
// restart (close 1012): the client reconnects with backoff, subscribes again and keeps receiving.
//
//   node e2e/foundation/3-realtime.mjs http://127.0.0.1:22410     (needs scripts/backend.sh: it restarts the server)
import { axe, finish, launch, restartServer, seeder, shots, signIn, sleep, waitFor } from '../lib.mjs';
import { SHOTS, expectMain, lastReply, socketStatus, waitConnected } from './shared.js';

const s = await launch(process.argv[2], { tag: 'foundation-realtime', out: SHOTS });
const { page } = s;
const sidebarHas = (re) =>
  page.evaluate((src) => new RegExp(src).test(document.querySelector('[data-testid="sidebar"]')?.innerText || ''), re.source);

try {
  const seed = await seeder(s.BASE);
  await seed.shareModels();
  const ann = await seed.user({ name: 'Ann Lee' });
  const bob = await seed.user({ name: 'Bob Stone' });
  const chat = await seed.chat({ title: 'Quarterly numbers', message: 'Hello' }, ann);
  const bobsChat = await seed.chat({ title: 'Private to Bob' }, bob);

  await s.step('ready: the server subscribed the user and instance topics', async () => {
    await signIn(s, ann);
    await waitConnected(s);
    const ready = await s.frame((f) => f.type === 'ready');
    const subs = ready.subscriptions.join(' ');
    if (!subs.includes(`user:${ann.id}`) || !subs.includes('instance')) throw new Error(`subscriptions ${subs}`);
    if (subs.includes('admin')) throw new Error('a user got the admin topic');
    if (ready.heartbeatSeconds !== 25) throw new Error(`heartbeat ${ready.heartbeatSeconds}`);
  });

  await s.step('receive: a rename on another device updates the sidebar live', async () => {
    await waitFor(() => sidebarHas(/Quarterly numbers/), { what: 'chat in the sidebar' });
    const t0 = Date.now();
    await seed.call('PATCH', `/api/v1/chats/${chat.id}`, { title: 'Renamed live' }, ann);
    await s.frame((f) => f.type === 'event' && f.event === 'chat.updated' && f.data.chatId === chat.id, { since: t0 });
    await waitFor(() => sidebarHas(/Renamed live/), { what: 'renamed chat in the sidebar' });
    console.error(`[${s.tag}] sidebar updated ${Date.now() - t0} ms after the rename`);
  });

  await s.step('subscribe: opening a chat subscribes to chat:<id>', async () => {
    const t0 = Date.now();
    await s.goto(`/c/${chat.id}`, { waitFor: '[data-testid="message-assistant"]' });
    await s.frame((f) => f.dir === 'in' && f.type === 'subscribed' && f.topic === `chat:${chat.id}`, { since: t0 });
    const sent = s.frames.find((f) => f.dir === 'out' && f.type === 'subscribe' && f.topic === `chat:${chat.id}` && f.at >= t0);
    if (!sent?.ref) throw new Error('no subscribe frame with a ref');
  });

  await s.step('a run started on another device streams into the open chat', async () => {
    const t0 = Date.now();
    const started = seed.send(chat.id, 'Asked from my phone', {}, ann);
    await expectMain(s, /Asked from my phone/);
    await s.frame((f) => f.type === 'event' && f.topic === `chat:${chat.id}` && f.event === 'message.delta', { since: t0 });
    await waitFor(async () => (await lastReply(page))?.status === 'completed', { what: 'the followed reply completed', timeout: 30000 });
    const { run } = await started;
    const thread = await seed.call('GET', `/api/v1/chats/${chat.id}/thread`, undefined, ann);
    const stored = thread.items[thread.items.length - 1];
    const shown = await lastReply(page);
    if (stored.id !== run.messageIds[0] || shown.text !== stored.content) throw new Error('the followed reply differs from the stored one');
  });

  await s.step("another user's chat topic is refused (not_found), like HTTP", async () => {
    s.expectHttp(404, new RegExp(`^/api/v1/chats/${bobsChat.id}(/thread)?$`), 'GET');
    s.expectRealtimeError('not_found');
    const t0 = Date.now();
    await s.goto(`/c/${bobsChat.id}`, { waitFor: '[data-testid="sidebar"]' });
    await expectMain(s, /Chat unavailable/);
    const err = await s.frame((f) => f.type === 'error' && f.topic === `chat:${bobsChat.id}`, { since: t0 });
    if (err.code !== 'not_found') throw new Error(`error code ${err.code}`);
  });

  await s.step('the server restarts: the client reconnects, subscribes again and keeps receiving', async () => {
    s.expectReconnects();
    await s.goto(`/c/${chat.id}`, { waitFor: '[data-testid="message-assistant"]' });
    await waitConnected(s);
    const t0 = Date.now();
    const seen = new Set();
    let polling = true;
    const poll = (async () => {
      while (polling) {
        const st = await socketStatus(s);
        if (st) seen.add(st);
        await sleep(50);
      }
    })();
    await restartServer(s.BASE);
    await waitConnected(s, page, 40000);
    polling = false;
    await poll;
    if (!seen.has('Connecting…') && !seen.has('Offline')) throw new Error(`the status never left Connected: ${[...seen]}`);
    const readies = s.frames.filter((f) => f.type === 'ready' && f.at >= t0);
    if (readies.length !== 1) throw new Error(`${readies.length} ready frames after the restart`);
    await s.frame((f) => f.dir === 'out' && f.type === 'subscribe' && f.topic === `chat:${chat.id}`, { since: t0, what: 'subscribe again' });
    await s.frame((f) => f.dir === 'in' && f.type === 'subscribed' && f.topic === `chat:${chat.id}`, { since: t0 });
    console.error(`[${s.tag}] back after ${Date.now() - t0} ms; statuses seen: ${[...seen].join(', ')}`);
    const t1 = Date.now();
    await seed.call('PATCH', `/api/v1/chats/${chat.id}`, { title: 'After the restart' }, ann);
    await waitFor(() => sidebarHas(/After the restart/), { what: 'event after the restart' });
    const seqs = s.frames.filter((f) => f.dir === 'in' && f.type === 'event' && f.at >= t1).map((f) => f.seq);
    if (new Set(seqs).size !== seqs.length) throw new Error(`duplicated events after the restart: ${seqs}`);
    await s.idle();
    await shots(s, SHOTS, 'chat-after-restart');
    await axe(s, 'chat-after-restart');
  });

  await finish(s);
} catch (err) {
  await finish(s, err);
}
