// Channels e2e, two people in two browsers: the owner (the admin) adds Bea (a user) as a member through the members
// editor; then everything live over realtime: unread and mention badges, the "New" divider and the read marker, new
// messages, typing, reactions, edits and deletes, a member's limits, and access removed while the channel is open.
// Steps name the acceptance criteria of spec/features/channels.md they cover.
//
//   node e2e/channels/2-live.mjs http://127.0.0.1:22540      (backend with ATRIUM_GENERAL_CHANNELS_ENABLED=true)
// Screenshots go to $ATRIUM_SHOTS (default reports/ar-channels).
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { axe, finish, launch, seeder, shots, signIn, sleep, waitFor } from '../lib.mjs';
import { SEL, menuItems, messages, openChannel, openTab, post, react, sideRow, typingText, waitMessage } from './support/helpers.mjs';

const HERE = path.dirname(fileURLToPath(import.meta.url));
const SHOTS = process.env.ATRIUM_SHOTS || path.resolve(HERE, '../../reports/ar-channels');
const base = process.argv[2];
const stamp = Date.now().toString(36).slice(-5);

const s = await launch(base, { tag: 'channels-live', out: SHOTS });
const { page } = s;
let b = null;
let seed;
let bea;
let channel;
let err;

try {
  await s.step('seed: Bea (a user) and the owner\'s channel', async () => {
    seed = await seeder(base);
    bea = await seed.user({ name: `Bea ${stamp}` });
    channel = await seed.call('POST', '/api/v1/channels', { name: 'release-team', description: 'Release coordination.' });
  });

  await s.step('the owner adds Bea as a member in the members editor', async () => {
    await signIn(s);
    await openChannel(s, channel.id);
    await page.click('[data-testid="channels-open-members"]');
    await page.waitForSelector('#channels-members-search', { visible: true });
    await page.type('#channels-members-search', `Bea ${stamp}`);
    await page.waitForSelector('[data-testid="channels-members-result"]', { visible: true });
    await page.click('[data-testid="channels-members-result"]');
    await page.waitForSelector('[data-testid="channels-member"]', { visible: true });
    await shots(s, SHOTS, 'members', {
      prepare: async () => {
        if (await page.$('[data-testid="channels-member"]')) return;
        await page.click('[data-testid="channels-open-members"]');
        await page.waitForSelector('#channels-members-search', { visible: true });
        await page.type('#channels-members-search', `Bea ${stamp}`);
        await page.waitForSelector('[data-testid="channels-members-result"]', { visible: true });
        await page.click('[data-testid="channels-members-result"]');
        await page.waitForSelector('[data-testid="channels-member"]', { visible: true });
      },
    });
    if (!(await page.$('[data-testid="channels-member"]'))) {
      await page.click('[data-testid="channels-open-members"]');
      await page.waitForSelector('#channels-members-search', { visible: true });
      await page.type('#channels-members-search', `Bea ${stamp}`);
      await page.waitForSelector('[data-testid="channels-members-result"]', { visible: true });
      await page.click('[data-testid="channels-members-result"]');
      await page.waitForSelector('[data-testid="channels-member"]', { visible: true });
    }
    await axe(s, 'members');
    await page.click('[data-testid="channels-members-save"]');
    await waitFor(async () => (await seed.call('GET', `/api/v1/channels/${channel.id}`)).access.grants.some((g) => g.principalId === bea.id && g.level === 'read'), {
      what: 'grant saved',
    });
    await page.keyboard.press('Escape');
    await waitFor(async () => !(await page.$('[data-testid="channels-settings"]')), { what: 'closed' });
  });

  await s.step('CHAN-30: Bea sees the channel; a message by the owner raises her unread badge live', async () => {
    b = await launch(base, { tag: 'channels-bea', out: SHOTS });
    await signIn(b, bea);
    await openTab(b.page);
    await waitFor(async () => (await sideRow(b.page, 'release-team')) != null, { what: "Bea's sidebar row" });
    if (await b.page.$('[data-testid="channels-side-new"]')) throw new Error('CHAN-2: a user without workspace.channels gets no "New channel"');
    await post(page, 'Morning! The release train leaves at noon.');
    await waitMessage(page, 'release train');
    await waitFor(async () => (await sideRow(b.page, 'release-team'))?.unread === 1, { what: 'unread 1 at Bea' });
    await b.page.waitForSelector('[data-testid="channels-tab-badge"]', { visible: true });
  });

  await s.step('CHAN-17: a mention through the @ picker gives Bea a mention badge', async () => {
    await page.click(SEL.composer);
    await page.type(SEL.composer, `@Bea`);
    await page.waitForSelector('[data-testid="channels-mention-option"]', { visible: true });
    const options = await page.$$eval('[data-testid="channels-mention-option"]', (els) => els.map((e) => e.textContent));
    if (!options.some((o) => o.includes(`Bea ${stamp}`))) throw new Error(`options: ${options.join(' | ')}`);
    await page.keyboard.press('Tab');
    await page.type(SEL.composer, 'can you check the notes?');
    await page.keyboard.press('Enter');
    const m = await waitMessage(page, 'can you check the notes');
    if (!m.text.includes(`@Bea ${stamp}`)) throw new Error(`shown as: ${m.text}`);
    const stored = await seed.call('GET', `/api/v1/channels/${channel.id}/messages/${m.id}`);
    if (!stored.content.includes(`<@user:${bea.id}>`) || stored.mentions.users[0]?.id !== bea.id) throw new Error(`stored: ${stored.content}`);
    await waitFor(async () => {
      const row = await sideRow(b.page, 'release-team');
      return row?.unread === 2 && row.mentions === '1';
    }, { what: 'unread 2, mention 1 at Bea' });
    await shots(b, SHOTS, 'sidebar-unread', { prepare: async () => openTab(b.page) });
  });

  await s.step('CHAN-31: Bea opens the channel: the "New" divider, then the badges clear', async () => {
    await openChannel(b, channel.id);
    await b.page.waitForSelector('[data-testid="channels-new-divider"]', { visible: true });
    await waitFor(async () => {
      const c = await seed.call('GET', `/api/v1/channels/${channel.id}`, undefined, bea);
      return c.unreadCount === 0 && c.mentionCount === 0;
    }, { what: 'read on the server' });
    await openTab(b.page);
    await waitFor(async () => {
      const row = await sideRow(b.page, 'release-team');
      return row && row.unread === 0 && row.mentions === '';
    }, { what: 'badges cleared' });
    if (await b.page.$('[data-testid="channels-tab-badge"]')) throw new Error('tab badge still shown');
  });

  await s.step('CHAN-13: a message arrives in the other browser within a second', async () => {
    const t0 = Date.now();
    await post(page, 'Tag v2.4 is cut.');
    await waitMessage(b.page, 'Tag v2.4 is cut', { timeout: 3000 });
    const ms = Date.now() - t0;
    if (ms > 2500) throw new Error(`took ${ms} ms`);
    // Being read while open: Bea's count does not grow.
    await sleep(800);
    const c = await seed.call('GET', `/api/v1/channels/${channel.id}`, undefined, bea);
    if (c.unreadCount !== 0) throw new Error(`unread while reading: ${c.unreadCount}`);
  });

  await s.step('CHAN-33: Bea types; the owner sees "… is typing"', async () => {
    await b.page.click(SEL.composer);
    await b.page.type(SEL.composer, 'Looks', { delay: 30 });
    await waitFor(async () => (await typingText(page)) === `Bea ${stamp} is typing…`, { timeout: 4000, what: 'typing at the owner' });
    await shots(s, SHOTS, 'live-typing', { sizes: [['1440', { width: 1440, height: 900 }]] });
    await b.page.type(SEL.composer, ' good to me');
    await b.page.keyboard.press('Enter');
    await waitMessage(page, 'Looks good to me');
    await waitFor(async () => (await typingText(page)) === '', { timeout: 8000, what: 'typing indicator gone' });
  });

  await s.step('CHAN-26: reactions show live, with whose they are', async () => {
    const target = (await messages(page)).find((m) => m.text.includes('Tag v2.4'));
    await react(page, target.id, '🎉');
    await waitFor(async () => (await messages(b.page)).find((m) => m.id === target.id)?.reactions.some((r) => r.emoji === '🎉' && r.count === 1 && !r.mine), {
      what: '🎉 at Bea (not hers)',
    });
    await b.page.click(`[data-id="${target.id}"] [data-testid="channels-reaction"][data-emoji="🎉"]`);
    await waitFor(async () => (await messages(page)).find((m) => m.id === target.id)?.reactions.some((r) => r.emoji === '🎉' && r.count === 2 && r.mine), {
      what: '🎉 2 at the owner',
    });
    await waitFor(async () => (await messages(b.page)).find((m) => m.id === target.id)?.reactions.some((r) => r.emoji === '🎉' && r.count === 2 && r.mine), {
      what: '🎉 2 at Bea, hers',
    });
    // Who reacted: the chip's label names them.
    await page.hover(`[data-id="${target.id}"] [data-testid="channels-reaction"][data-emoji="🎉"]`);
    await waitFor(
      async () => /Admin, Bea/.test(await page.$eval(`[data-id="${target.id}"] [data-testid="channels-reaction"][data-emoji="🎉"]`, (e) => e.getAttribute('aria-label'))),
      { what: 'who reacted' },
    );
  });

  await s.step('CHAN-6: a member edits only their own messages and can\'t pin', async () => {
    const own = (await messages(b.page)).find((m) => m.text.includes('Looks good to me'));
    const other = (await messages(b.page)).find((m) => m.text.includes('Tag v2.4'));
    const onOwn = await menuItems(b.page, own.id);
    const onOther = await menuItems(b.page, other.id);
    if (!onOwn.includes('channels-msg-edit') || !onOwn.includes('channels-msg-delete')) throw new Error(`own: ${onOwn}`);
    if (onOther.includes('channels-msg-edit') || onOther.includes('channels-msg-delete') || onOther.includes('channels-msg-pin')) {
      throw new Error(`someone else's: ${onOther}`);
    }
    // Settings are read-only for a member; the members list is not shown to them.
    await b.page.click('[data-testid="channels-open-settings"]');
    await b.page.waitForSelector('[data-testid="channels-settings"]', { visible: true });
    if (await b.page.$('#channels-settings-name')) throw new Error('a member should not rename');
    await b.page.click('#channels-settings-tab-members');
    await b.page.waitForSelector('[data-testid="channels-members-readonly"]', { visible: true });
    await shots(b, SHOTS, 'members-member', {
      prepare: async () => {
        if (await b.page.$('[data-testid="channels-members-readonly"]')) return;
        await b.page.click('[data-testid="channels-open-members"]');
        await b.page.waitForSelector('[data-testid="channels-members-readonly"]', { visible: true });
      },
    });
    await b.page.keyboard.press('Escape');
  });

  await s.step('CHAN-14 CHAN-15: the owner\'s edit and delete reach Bea live', async () => {
    const m = (await messages(page)).find((x) => x.text.includes('release train'));
    await seed.call('PATCH', `/api/v1/channels/${channel.id}/messages/${m.id}`, { content: 'Morning! The release train leaves at 13:00.' });
    await waitFor(async () => (await messages(b.page)).find((x) => x.id === m.id && x.edited && x.text.includes('13:00')), { what: 'edit at Bea' });
    await seed.call('DELETE', `/api/v1/channels/${channel.id}/messages/${m.id}`);
    await waitFor(async () => !(await messages(b.page)).some((x) => x.id === m.id), { what: 'delete at Bea' });
  });

  await s.step('CHAN-40: access removed while open: Bea is told, and the channel leaves her sidebar', async () => {
    // Bea's page learns it from the `channel.changed` that comes first: its refetch answers 404 ("not there or not
    // yours", the edge case "their next HTTP call returns 404"), then the topic ends with access_revoked.
    b.expectHttp(404, new RegExp(`^/api/v1/channels/${channel.id}$`), 'GET');
    await page.click('[data-testid="channels-open-members"]');
    await page.waitForSelector('[data-testid="channels-member-remove"]', { visible: true });
    await page.click('[data-testid="channels-member-remove"]');
    await page.click('[data-testid="channels-members-save"]');
    await waitFor(async () => (await seed.call('GET', `/api/v1/channels/${channel.id}`)).access.grants.length === 0, { what: 'grant removed' });
    await b.page.waitForSelector('[data-testid="channels-ended"]', { visible: true, timeout: 60000 });
    const text = await b.page.$eval('[data-testid="channels-ended"]', (e) => e.textContent);
    if (!/no longer have access/.test(text)) throw new Error(`notice: ${text}`);
    if (await b.page.$(SEL.composer)) throw new Error('no composer once access is gone');
    await openTab(b.page);
    await waitFor(async () => (await sideRow(b.page, 'release-team')) == null, { what: 'row removed' });
    await shots(b, SHOTS, 'access-removed', { sizes: [['1440', { width: 1440, height: 900 }]] });
  });
} catch (e) {
  err = e;
}
if (b) {
  // Bea's problems count too.
  for (const p of b.problems) s.problems.push({ step: `bea: ${p.step}`, what: p.what });
  for (const st of b.steps) if (!st.ok) s.steps.push({ ...st, step: `bea: ${st.step}` });
  await b.close();
}
await finish(s, err);
