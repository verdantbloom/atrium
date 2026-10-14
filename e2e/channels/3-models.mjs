// Channels e2e, models in a channel: a mentioned model's reply streams into the thread (shown as "… is replying" on
// the message), stopping it keeps the text so far, a mention inside a thread answers in that thread, and a member
// can stop only the replies they started. Steps name the acceptance criteria of spec/features/channels.md.
//
//   node e2e/channels/3-models.mjs http://127.0.0.1:22540
//   (backend with ATRIUM_GENERAL_CHANNELS_ENABLED=true and MOCK_LLM_ARGS="--latency-ms 40 --tokens 120": ~5 s replies)
import { finish, launch, seeder, signIn, sleep, waitFor } from '../lib.mjs';
import { SEL, openChannel, replies, waitMessage } from './support/helpers.mjs';

const base = process.argv[2];
const s = await launch(base, { tag: 'channels-models' });
const { page } = s;
let seed;
let channel;
let err;

const streamingReply = async () => (await replies(page)).find((r) => !r.pending && r.text.length > 0);

try {
  await s.step('seed: a channel, models usable by everyone', async () => {
    seed = await seeder(base);
    await seed.shareModels();
    channel = await seed.call('POST', '/api/v1/channels', { name: 'models-at-work' });
    await signIn(s);
    await openChannel(s, channel.id);
  });

  let top;
  await s.step('CHAN-21: the reply streams into the thread; the message says the model is replying', async () => {
    await page.click(SEL.composer);
    await page.type(SEL.composer, 'Draft the notes @mock');
    await page.waitForSelector('[data-testid="channels-mention-option"]', { visible: true });
    await page.keyboard.press('Enter');
    await page.keyboard.press('Enter');
    top = await waitMessage(page, 'Draft the notes');
    await page.waitForSelector(SEL.thread, { visible: true });
    await page.waitForFunction(
      (id) => /mock is replying/.test(document.querySelector(`[data-testid="channels-list"] [data-id="${id}"] [data-testid="channels-thread-link"]`)?.textContent || ''),
      {},
      top.id,
    );
    const a = await waitFor(streamingReply, { what: 'first text' });
    await sleep(700);
    const b = await streamingReply();
    if (!(b.text.length > a.text.length)) throw new Error(`no growth: ${a.text.length} -> ${b.text.length}`);
    await page.waitForSelector('[data-testid="channels-thread"] [data-testid="channels-msg-stop"]', { visible: true });
  });

  await s.step('CHAN-23: Stop keeps the text so far and marks the reply stopped', async () => {
    await page.click('[data-testid="channels-thread"] [data-testid="channels-msg-stop"]');
    await page.waitForSelector('[data-testid="channels-thread"] [data-testid="channels-msg-stopped"]', { visible: true });
    const list = await seed.call('GET', `/api/v1/channels/${channel.id}/messages/${top.id}/replies`);
    const r = list.items.find((x) => x.author.type === 'model');
    if (r.status !== 'stopped' || !r.content) throw new Error(`stored: ${r.status} "${r.content}"`);
    const shown = (await replies(page)).find((x) => x.id === r.id);
    if (shown.text !== r.content.trim() && !r.content.includes(shown.text.slice(0, 20))) throw new Error('shown text differs from the stored text');
    await page.waitForFunction(
      (id) => !/is replying/.test(document.querySelector(`[data-testid="channels-list"] [data-id="${id}"] [data-testid="channels-thread-link"]`)?.textContent || ''),
      {},
      top.id,
    );
  });

  await s.step('CHAN-21: a mention in a thread reply answers in the same thread, to completion', async () => {
    await page.click(SEL.threadComposer);
    await page.type(SEL.threadComposer, 'Now a short version, @mock');
    await page.waitForSelector('[data-testid="channels-mention-option"]', { visible: true });
    await page.keyboard.press('Enter'); // picks the model
    await page.keyboard.press('Enter'); // sends
    await waitFor(async () => (await replies(page)).length === 3, { timeout: 5000, what: 'reply + model placeholder' });
    await waitFor(
      async () => {
        const list = await seed.call('GET', `/api/v1/channels/${channel.id}/messages/${top.id}/replies`);
        return list.items.filter((x) => x.author.type === 'model').some((x) => x.status === 'complete');
      },
      { timeout: 20000, what: 'second reply complete' },
    );
    await waitFor(async () => !(await page.$('[data-testid="channels-thread"] [data-testid="channels-msg-stop"]')), { what: 'no stop button when done' });
    const list = await seed.call('GET', `/api/v1/channels/${channel.id}/messages/${top.id}/replies`);
    const done = list.items.filter((x) => x.author.type === 'model').find((x) => x.status === 'complete');
    await waitFor(async () => (await replies(page)).find((x) => x.id === done.id)?.text.length >= Math.min(20, done.content.length), { what: 'final text shown' });
  });

  await s.step('CHAN-23: a member may not stop a reply someone else started', async () => {
    const bea = await seed.user({ name: 'Bea Models' });
    const c = await seed.call('GET', `/api/v1/channels/${channel.id}`);
    await seed.call('PATCH', `/api/v1/channels/${channel.id}`, { access: { everyone: 'none', grants: [{ principalType: 'user', principalId: bea.id, level: 'read' }] } }, undefined, {
      headers: { 'If-Match': `"${c.version}"` },
    });
    const b = await launch(base, { tag: 'channels-models-bea' });
    try {
      await signIn(b, bea);
      await openChannel(b, channel.id, `?thread=${top.id}`);
      await b.page.waitForSelector(SEL.thread, { visible: true });
      await seed.call('POST', `/api/v1/channels/${channel.id}/messages`, { content: 'One more, <@model:mock>', parentId: top.id });
      await waitFor(async () => (await replies(b.page)).length === 5, { timeout: 8000, what: 'new model reply at Bea' });
      await sleep(500);
      if (await b.page.$('[data-testid="channels-thread"] [data-testid="channels-msg-stop"]')) throw new Error('a member got Stop on a reply they did not start');
      await waitFor(async () => !(await page.$('[data-testid="channels-thread"] [data-testid="channels-msg-stop"]')), { timeout: 20000, what: 'finished' });
    } finally {
      for (const p of b.problems) s.problems.push({ step: `bea: ${p.step}`, what: p.what });
      await b.close();
    }
  });
} catch (e) {
  err = e;
}
await finish(s, err);
