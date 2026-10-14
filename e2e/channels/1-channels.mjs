// Channels e2e, one person (the admin, owner of what they create): the Channels tab, creating a channel (name rules),
// posting Markdown, editing, reactions (quick emoji and :shortcode:), a thread in the side panel, pins, attachments,
// search, "Mark unread", deleting (gone or a tombstone), settings (rename, describe), archive and reopen, deleting the
// channel. Steps name the acceptance criteria of spec/features/channels.md they cover.
//
//   node e2e/channels/1-channels.mjs http://127.0.0.1:22540      (backend with ATRIUM_GENERAL_CHANNELS_ENABLED=true)
// Screenshots go to $ATRIUM_SHOTS (default reports/ar-channels).
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { axe, finish, launch, noSidewaysScroll, retype, seeder, shots, signIn, sleep, waitFor, waitPath } from '../lib.mjs';
import { SEL, action, menu, messages, openChannel, openTab, post, react, replies, sideRow, waitMessage } from './support/helpers.mjs';

const HERE = path.dirname(fileURLToPath(import.meta.url));
const SHOTS = process.env.ATRIUM_SHOTS || path.resolve(HERE, '../../reports/ar-channels');
const base = process.argv[2];

const s = await launch(base, { tag: 'channels', out: SHOTS });
const { page } = s;
let seed;
let channel;
let err;

const titleText = () => page.$eval(SEL.title, (e) => e.textContent.trim());

try {
  await s.step('seed: models usable by everyone', async () => {
    seed = await seeder(base);
    await seed.shareModels();
  });

  await s.step('the Channels tab is empty at first', async () => {
    await signIn(s);
    await openTab(page);
    await page.waitForSelector('[data-testid="channels-side-empty"]', { visible: true });
    await shots(s, SHOTS, 'sidebar-empty', { prepare: async () => openTab(page) });
  });

  await s.step('CHAN-3: an invalid name is explained before sending', async () => {
    await openTab(page);
    await page.click('[data-testid="channels-side-new"]');
    await page.waitForSelector('[data-testid="channels-create-dialog"]', { visible: true });
    await page.type('#channels-create-name', 'Release Team');
    await page.waitForFunction(() => /no spaces/.test(document.querySelector('[data-testid="channels-create-dialog"]').textContent));
    await page.click('[data-testid="channels-create-submit"]');
    await sleep(300);
    if (!(await page.$('[data-testid="channels-create-dialog"]'))) throw new Error('an invalid name should keep the dialog open');
  });

  await s.step('CHAN-1: "#Release-Team" becomes #release-team, private, owned by me', async () => {
    // Screenshots reload the page when they switch to the phone: open and fill the dialog again if it went away.
    const fill = async () => {
      if (!(await page.$('[data-testid="channels-create-dialog"]'))) {
        await openTab(page);
        await page.click('[data-testid="channels-side-new"]');
        await page.waitForSelector('#channels-create-name', { visible: true });
      }
      await retype(s, '#channels-create-name', '#Release-Team');
      await retype(s, '#channels-create-description', 'Release coordination. Mention a model to get a summary.');
      await page.waitForFunction(() => /It will be #release-team/.test(document.querySelector('[data-testid="channels-create-dialog"]').textContent));
    };
    await fill();
    await shots(s, SHOTS, 'create-dialog', { prepare: fill });
    await fill();
    await axe(s, 'create-dialog');
    await page.click('[data-testid="channels-create-submit"]');
    await waitPath(s, /^\/channels\/[0-9a-f-]+$/);
    await page.waitForSelector(SEL.title, { visible: true });
    if ((await titleText()) !== '#release-team') throw new Error(`title: ${await titleText()}`);
    const id = new URL(page.url()).pathname.split('/').pop();
    channel = await seed.call('GET', `/api/v1/channels/${id}`);
    if (channel.myAccess !== 'owner' || channel.access.everyone !== 'none' || channel.archived) throw new Error(JSON.stringify(channel));
    await openTab(page);
    await waitFor(async () => (await sideRow(page, 'release-team')) != null, { what: 'sidebar row' });
  });

  await s.step('CHAN-3: a second #release-team is refused with the reason', async () => {
    s.expectHttp(409, /^\/api\/v1\/channels$/, 'POST');
    await page.click('[data-testid="channels-side-new"]');
    await page.waitForSelector('#channels-create-name', { visible: true });
    await page.type('#channels-create-name', 'RELEASE-team');
    await page.click('[data-testid="channels-create-submit"]');
    await page.waitForFunction(() => /already called #release-team/.test(document.querySelector('[data-testid="channels-create-dialog"]')?.textContent || ''));
    await page.keyboard.press('Escape');
    await waitFor(async () => !(await page.$('[data-testid="channels-create-dialog"]')), { what: 'dialog closed' });
  });

  let first;
  await s.step('CHAN-13: posting Markdown shows it rendered, at once', async () => {
    await post(page, 'The **release checklist** is ready: `v2.4`');
    first = await waitMessage(page, 'release checklist');
    const strong = await page.$eval(`[data-id="${first.id}"] [data-testid="channels-msg-body"] strong`, (e) => e.textContent);
    if (strong !== 'release checklist') throw new Error(`markdown: ${strong}`);
    await page.$eval(`[data-id="${first.id}"] [data-testid="channels-msg-body"] code`, (e) => e.textContent);
    const stored = await seed.call('GET', `/api/v1/channels/${channel.id}/messages/${first.id}`);
    if (stored.content !== 'The **release checklist** is ready: `v2.4`') throw new Error(`stored: ${stored.content}`);
  });

  await s.step('CHAN-14: editing my message marks it edited', async () => {
    await menu(page, first.id, 'channels-msg-edit');
    const input = `[data-id="${first.id}"] [data-testid="channels-composer-input"]`;
    await page.waitForSelector(input, { visible: true });
    await page.keyboard.press('End');
    await page.keyboard.type(' (final)');
    await page.keyboard.press('Enter');
    await waitFor(async () => (await messages(page)).find((m) => m.id === first.id && m.edited && m.text.includes('(final)')), { what: 'edited' });
    const stored = await seed.call('GET', `/api/v1/channels/${channel.id}/messages/${first.id}`);
    if (!stored.editedAt) throw new Error('editedAt not set');
  });

  await s.step('CHAN-26 CHAN-27: react with 👍 and :party_parrot:, toggle 👍 off', async () => {
    await react(page, first.id, '👍');
    await waitFor(async () => (await messages(page)).find((m) => m.id === first.id)?.reactions.some((r) => r.emoji === '👍' && r.count === 1 && r.mine), {
      what: '👍 mine',
    });
    await react(page, first.id, ':party_parrot:');
    await waitFor(async () => (await messages(page)).find((m) => m.id === first.id)?.reactions.length === 2, { what: 'two reactions' });
    await page.click(`[data-id="${first.id}"] [data-testid="channels-reaction"][data-emoji="👍"]`);
    await waitFor(async () => {
      const r = (await messages(page)).find((m) => m.id === first.id).reactions;
      return r.length === 1 && r[0].emoji === ':party_parrot:';
    }, { what: '👍 removed' });
    await react(page, first.id, '👍');
  });

  await s.step('CHAN-11: a reply in the thread panel; the message shows the count', async () => {
    await action(page, first.id, 'channels-msg-reply');
    await waitPath(s, /^\/channels\/[0-9a-f-]+$/);
    await page.waitForSelector(SEL.thread, { visible: true });
    if (!new URL(page.url()).search.includes(`thread=${first.id}`)) throw new Error(`thread not in the URL: ${page.url()}`);
    await post(page, 'Step 3 of the checklist is done.', SEL.threadComposer);
    await waitMessage(page, 'Step 3 of the checklist', { scope: '[data-testid="channels-replies"]' });
    await page.waitForFunction((id) => /1 reply/.test(document.querySelector(`[data-testid="channels-list"] [data-id="${id}"] [data-testid="channels-thread-link"]`)?.textContent || ''), {}, first.id);
    const list = await seed.call('GET', `/api/v1/channels/${channel.id}/messages/${first.id}/replies`);
    if (list.items.length !== 1) throw new Error(`replies: ${list.items.length}`);
  });

  await s.step('CHAN-21 (owner): mentioning a model with @ opens its thread and the reply arrives', async () => {
    await page.click('[data-testid="channels-thread-close"]');
    await waitFor(async () => !(await page.$(SEL.thread)), { what: 'thread closed' });
    await page.click(SEL.composer);
    await page.type(SEL.composer, 'Summary please @mo');
    await page.waitForSelector('[data-testid="channels-mention-list"]', { visible: true });
    await page.keyboard.press('Enter');
    const text = await page.$eval(SEL.composer, (e) => e.value);
    if (text !== 'Summary please @mock ') throw new Error(`after picking: "${text}"`);
    await page.keyboard.press('Enter');
    const m = await waitMessage(page, 'Summary please @mock');
    await page.waitForSelector(SEL.thread, { visible: true });
    await waitFor(async () => (await replies(page)).some((r) => r.text.length > 20 && !r.pending), { timeout: 20000, what: 'model reply' });
    const stored = await seed.call('GET', `/api/v1/channels/${channel.id}/messages/${m.id}`);
    if (stored.content !== 'Summary please <@model:mock> ') throw new Error(`token not sent: ${stored.content}`);
    await waitFor(async () => (await seed.call('GET', `/api/v1/channels/${channel.id}/messages/${m.id}/replies`)).items.some((r) => r.status === 'complete'), {
      what: 'complete',
    });
  });

  await s.step('screens: the channel and a thread', async () => {
    await sleep(400);
    await shots(s, SHOTS, 'channel-thread', {
      prepare: async (size) => {
        if (size === '390') await page.waitForSelector(SEL.thread, { visible: true });
      },
    });
    await axe(s, 'channel-thread');
    await page.click('[data-testid="channels-thread-close"]');
    await waitFor(async () => !(await page.$(SEL.thread)), { what: 'thread closed' });
    await page.mouse.move(5, 5);
    await shots(s, SHOTS, 'channel');
    await axe(s, 'channel');
    await noSidewaysScroll(s, 'channel', [320, 390, 768, 1024, 1440]);
  });

  let second;
  let third;
  await s.step('CHAN-29: pin a message; the pins list shows it; unpin', async () => {
    await post(page, 'Freeze starts Friday.');
    second = await waitMessage(page, 'Freeze starts Friday');
    await menu(page, second.id, 'channels-msg-pin');
    await page.waitForFunction((id) => !!document.querySelector(`[data-id="${id}"] .channels-msg-pinned`), {}, second.id);
    await page.click('[data-testid="channels-open-pins"]');
    await page.waitForSelector('[data-testid="channels-pins"] [data-testid="channels-found-row"]', { visible: true });
    const pinned = await page.$eval('[data-testid="channels-pins"]', (e) => e.textContent);
    if (!pinned.includes('Freeze starts Friday') || !pinned.includes('Pinned by Admin')) throw new Error(`pins: ${pinned}`);
    await shots(s, SHOTS, 'pins', {
      prepare: async () => {
        if (await page.$('[data-testid="channels-pins"]')) return;
        await page.click('[data-testid="channels-open-pins"]');
        await page.waitForSelector('[data-testid="channels-pins"] [data-testid="channels-found-row"]', { visible: true });
      },
    });
    await page.keyboard.press('Escape');
    await waitFor(async () => !(await page.$('[data-testid="channels-pins"]')), { what: 'pins closed' });
    await menu(page, second.id, 'channels-msg-pin');
    await page.waitForFunction((id) => !document.querySelector(`[data-id="${id}"] .channels-msg-pinned`), {}, second.id);
    const pins = await seed.call('GET', `/api/v1/channels/${channel.id}/pins`);
    if (pins.items.length !== 0) throw new Error('still pinned');
  });

  await s.step('CHAN-9: a file attached to a message can be downloaded', async () => {
    const input = await page.$('[data-testid="channels-composer"] input[type="file"]');
    const file = path.join(HERE, 'support', 'checklist.txt');
    await input.uploadFile(file);
    await page.waitForFunction(() => /B$/.test(document.querySelector('[data-testid="channels-upload"] .channels-upload-state')?.textContent || ''));
    await post(page, 'The checklist file');
    third = await waitMessage(page, 'The checklist file');
    const href = await page.$eval(`[data-id="${third.id}"] [data-testid="channels-file"]`, (e) => e.getAttribute('href'));
    const status = await page.evaluate(async (u) => (await fetch(u)).status, href);
    if (status !== 200) throw new Error(`download: ${status}`);
  });

  await s.step('CHAN-35: search finds a reply and opens its thread', async () => {
    await page.click('[data-testid="channels-open-search"]');
    await page.waitForSelector('#channels-search-input', { visible: true });
    await page.type('#channels-search-input', 'checklist');
    await page.waitForSelector('[data-testid="channels-search-results"]', { visible: true });
    const rows = await page.$$eval('[data-testid="channels-search-results"] [data-testid="channels-found-row"]', (els) => els.map((e) => e.textContent));
    const reply = rows.findIndex((r) => r.includes('Step 3') && r.includes('in a thread'));
    if (reply < 0) throw new Error(`results: ${rows.join(' | ')}`);
    const buttons = await page.$$('[data-testid="channels-search-results"] [data-testid="channels-found-row"]');
    await buttons[reply].click();
    await page.waitForSelector(SEL.thread, { visible: true });
    await waitMessage(page, 'Step 3 of the checklist', { scope: '[data-testid="channels-replies"]' });
    await page.click('[data-testid="channels-thread-close"]');
  });

  await s.step('CHAN-32: "Mark unread" moves the marker back; the divider and badge show', async () => {
    await menu(page, second.id, 'channels-msg-unread');
    await page.waitForSelector('[data-testid="channels-new-divider"]', { visible: true });
    const c = await seed.call('GET', `/api/v1/channels/${channel.id}`);
    if (c.lastReadMessageId >= second.id) throw new Error(`marker not moved back: ${c.lastReadMessageId}`);
  });

  await s.step('CHAN-15 CHAN-16: deleting removes a message; one with replies leaves a tombstone', async () => {
    await menu(page, third.id, 'channels-msg-delete');
    await page.click('[data-testid="confirm-dialog-confirm"]');
    await waitFor(async () => !(await messages(page)).some((m) => m.id === third.id), { what: 'gone' });
    await seed.call('GET', `/api/v1/channels/${channel.id}/messages/${third.id}`).then(
      () => {
        throw new Error('still there');
      },
      (e) => {
        if (e.status !== 404) throw e;
      },
    );
    await menu(page, first.id, 'channels-msg-delete');
    await page.click('[data-testid="confirm-dialog-confirm"]');
    await waitFor(async () => (await messages(page)).find((m) => m.id === first.id)?.deleted, { what: 'tombstone' });
    const m = (await messages(page)).find((x) => x.id === first.id);
    if (m.reactions.length) throw new Error('a tombstone keeps no reactions');
  });

  await s.step('settings: rename and describe the channel (writers)', async () => {
    await page.click('[data-testid="channels-open-settings"]');
    await page.waitForSelector('#channels-settings-name', { visible: true });
    await retype(s, '#channels-settings-name', 'release-crew');
    await retype(s, '#channels-settings-description', 'Ship it together.');
    await shots(s, SHOTS, 'settings', {
      prepare: async () => {
        if (await page.$('[data-testid="channels-settings"]')) return;
        await page.click('[data-testid="channels-open-settings"]');
        await page.waitForSelector('#channels-settings-name', { visible: true });
      },
    });
    await axe(s, 'settings');
    if (!(await page.$('[data-testid="channels-settings"]'))) {
      await page.click('[data-testid="channels-open-settings"]');
      await page.waitForSelector('#channels-settings-name', { visible: true });
      await retype(s, '#channels-settings-name', 'release-crew');
      await retype(s, '#channels-settings-description', 'Ship it together.');
    }
    await page.click('[data-testid="channels-settings-save"]');
    await waitFor(async () => (await titleText()) === '#release-crew', { what: 'renamed title' });
    await page.waitForFunction(() => document.querySelector('[data-testid="channels-desc"]')?.textContent === 'Ship it together.');
  });

  await s.step('CHAN-34: archiving makes it read-only and moves it to "Archived"; reopen', async () => {
    await page.click('[data-testid="channels-archive"]');
    await page.click('[data-testid="confirm-dialog-confirm"]');
    await page.waitForSelector('[data-testid="channels-ended"]', { visible: true });
    if (await page.$(SEL.composer)) throw new Error('an archived channel has no composer');
    await page.hover(`[data-id="${second.id}"]`);
    if (await page.$(`[data-id="${second.id}"] [data-testid="channels-msg-react"]`)) throw new Error('no reactions in an archived channel');
    await openTab(page);
    await waitFor(async () => (await sideRow(page, 'release-crew')) == null, { what: 'left the sidebar' });
    await s.goto('/channels', { waitFor: '[data-testid="channels-index"]' });
    // Screenshots reload the page (phone): show the archived list again when it went back to the active one.
    const archivedList = async () => {
      await page.waitForSelector('[data-testid="channels-archived-toggle"]', { visible: true });
      if ((await page.$eval('[data-testid="channels-archived-toggle"]', (e) => e.getAttribute('aria-pressed'))) !== 'true') {
        await page.click('[data-testid="channels-archived-toggle"]');
      }
      await page.waitForFunction(() => /release-crew/.test(document.querySelector('[data-testid="channels-index-list"]')?.textContent || ''));
    };
    await archivedList();
    await shots(s, SHOTS, 'index-archived', { prepare: archivedList });
    await archivedList();
    await page.click('[data-testid="channels-index-row"]');
    await page.waitForSelector('[data-testid="channels-ended"]', { visible: true });
    await page.click('[data-testid="channels-open-settings"]');
    await page.waitForSelector('[data-testid="channels-archive"]', { visible: true });
    await page.click('[data-testid="channels-archive"]');
    await waitFor(async () => !(await page.$('[data-testid="channels-ended"]')), { what: 'reopened' });
    await page.waitForSelector(SEL.composer, { visible: true });
  });

  await s.step('the channel list: search by name', async () => {
    await seed.call('POST', '/api/v1/channels', { name: 'homelab', description: 'Racks and cables' });
    await s.goto('/channels', { waitFor: '[data-testid="channels-index-list"]' });
    await page.type('#channels-search', 'rack');
    await waitFor(
      async () => {
        const names = await page.$$eval('[data-testid="channels-index-row"] .channels-index-name .truncate', (els) => els.map((e) => e.textContent));
        return names.length === 1 && names[0] === 'homelab';
      },
      { what: 'search by description' },
    );
    await retype(s, '#channels-search', '');
    await waitFor(async () => (await page.$$('[data-testid="channels-index-row"]')).length === 2, { what: 'both listed' });
    await shots(s, SHOTS, 'index');
    await axe(s, 'index');
    await noSidewaysScroll(s, 'index');
  });

  await s.step('CHAN-36: deleting the channel', async () => {
    await openChannel(s, channel.id);
    await page.click('[data-testid="channels-open-settings"]');
    await page.waitForSelector('[data-testid="channels-delete"]', { visible: true });
    await page.click('[data-testid="channels-delete"]');
    await page.click('[data-testid="confirm-dialog-confirm"]');
    await waitPath(s, /^\/channels$/);
    s.expectHttp(404, new RegExp(`/api/v1/channels/${channel.id}$`), 'GET');
    s.expectRealtimeError('not_found');
    await s.goto(`/channels/${channel.id}`);
    await page.waitForSelector('[data-testid="channels-not-found"]', { visible: true });
  });
} catch (e) {
  err = e;
}
await finish(s, err);
