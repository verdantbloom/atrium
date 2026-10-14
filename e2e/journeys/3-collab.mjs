// Journey 3, collaboration: Rosa (an admin) and Bea work together, each in her own browser.
//
//  1. Rosa writes a note and shares it with Bea (can edit). Bea's bell lights up; the notification opens the note.
//  2. Both type in the note at the same time: both see both texts, and the server stores the merged text.
//  3. Rosa opens a channel, adds Bea, and mentions her: Bea's bell and the channel's mention badge show it live.
//  4. Rosa asks a model in the channel (@mock): the reply streams into the thread, and Bea sees it arrive.
//  5. Bea reads her notifications (the share, the mention) and marks them read: the bell clears.
// Screens: the shared note with both people, the channel thread with the model's reply, the notifications panel.
import { axe, finish, launch, noSidewaysScroll, seeder, shots, signIn, waitFor, waitPath } from '../lib.mjs';
import { SEL, openTab, post, replies, sideRow, waitMessage } from '../channels/support/helpers.mjs';
import { badge, openPanel, rows } from '../notifications/helpers.js';
import { editorReady, editorText, openNote, typeInEditor, waitSaved, waitServerText } from '../notes/support/helpers.mjs';
import { SHOTS } from './lib/journey.js';

const base = process.argv[2];
const s = await launch(base, { tag: 'journey:collab', out: SHOTS });
const { page } = s;
let b;
const TITLE = 'Harbour festival plan';

try {
  const seed = await seeder(base);
  await seed.shareModels(['mock']);
  const BEA = await seed.user({ name: 'Bea Brook' });
  let noteId;

  await s.step('Rosa writes a note', async () => {
    await signIn(s);
    await s.goto('/notes', { waitFor: '[data-testid="notes-new"]' });
    await page.click('[data-testid="notes-new"]');
    await waitPath(s, /^\/notes\/[0-9a-f-]{36}$/);
    noteId = new URL(page.url()).pathname.split('/')[2];
    await editorReady(page);
    await page.keyboard.type(TITLE);
    await typeInEditor(page, 'Stalls along the quay.');
    await waitSaved(page);
  });

  await s.step('she shares it with Bea, who can edit', async () => {
    await page.click('[data-testid="notes-access-summary"]');
    await page.waitForSelector('[data-testid="notes-access-dialog"]', { visible: true });
    await page.type('#notes-access-search', 'Bea Brook');
    await page.waitForSelector('[data-testid="notes-access-result"]', { visible: true });
    await page.click('[data-testid="notes-access-result"]');
    await page.waitForSelector('[data-testid="notes-access-row"]', { visible: true });
    await page.select('[data-testid="notes-access-row"] select', 'write');
    await page.click('[data-testid="notes-access-save"]');
    await waitFor(async () => !(await page.$('[data-testid="notes-access-dialog"]')), { what: 'dialog closed' });
    await waitFor(async () => (await page.$eval('[data-testid="notes-access-summary"]', (e) => e.textContent)) === 'Shared with 1', { what: 'shared' });
  });

  await s.step('Bea\'s bell shows the share; the notification opens the note', async () => {
    b = await launch(base, { tag: 'journey:collab:bea', out: SHOTS });
    await signIn(b, BEA);
    await waitFor(async () => (await badge(b)) === '1', { what: "Bea's bell: 1" });
    await openPanel(b);
    const r = await rows(b);
    if (r.length !== 1 || r[0].kind !== 'share' || !r[0].text.includes(TITLE)) throw new Error(`rows ${JSON.stringify(r)}`);
    await b.navigating(async () => {
      await b.page.click('[data-testid="notification"][data-kind="share"] [data-testid="notification-open"]');
      await waitPath(b, new RegExp(`^/notes/${noteId}$`));
    });
    await editorReady(b.page);
    await waitFor(async () => (await editorText(b.page)).includes('Stalls along the quay.'), { what: 'the text at Bea' });
  });

  await s.step('both type at once; both see both texts; the server keeps the merge', async () => {
    await Promise.all([typeInEditor(page, '\nMusic from six.'), typeInEditor(b.page, '\nFireworks at ten.')]);
    let both = '';
    await waitFor(
      async () => {
        const [x, y] = await Promise.all([editorText(page), editorText(b.page)]);
        both = x;
        return x === y && x.includes('Music from six.') && x.includes('Fireworks at ten.');
      },
      { what: 'the two texts converge' },
    );
    await Promise.all([waitSaved(page), waitSaved(b.page)]);
    await waitServerText(seed, noteId, both);
    await waitFor(async () => (await page.$$eval('[data-testid="notes-peer"]', (els) => els.map((e) => e.getAttribute('title')))).includes('Bea Brook'), { what: 'Rosa sees Bea here' });
    await shots(s, SHOTS, 'collab-note', { prepare: () => editorReady(page) });
    await axe(s, 'shared note');
    await noSidewaysScroll(s, 'shared note');
  });

  let channel;
  await s.step('Rosa opens a channel and adds Bea', async () => {
    await s.goto('/', { waitFor: SEL.tab });
    await openTab(page);
    await page.click('[data-testid="channels-side-new"]');
    await page.waitForSelector('#channels-create-name', { visible: true });
    await page.type('#channels-create-name', 'harbour-festival');
    await page.type('#channels-create-description', 'Planning the festival. Mention a model for a summary.');
    await page.click('[data-testid="channels-create-submit"]');
    await waitPath(s, /^\/channels\/[0-9a-f-]+$/);
    await page.waitForSelector(SEL.title, { visible: true });
    channel = { id: new URL(page.url()).pathname.split('/').pop() };
    await page.click('[data-testid="channels-open-members"]');
    await page.waitForSelector('#channels-members-search', { visible: true });
    await page.type('#channels-members-search', 'Bea Brook');
    await page.waitForSelector('[data-testid="channels-members-result"]', { visible: true });
    await page.click('[data-testid="channels-members-result"]');
    await page.waitForSelector('[data-testid="channels-member"]', { visible: true });
    await page.click('[data-testid="channels-members-save"]');
    await waitFor(async () => (await seed.call('GET', `/api/v1/channels/${channel.id}`)).access.grants.some((g) => g.principalId === BEA.id), { what: 'Bea added' });
    await page.keyboard.press('Escape');
    await waitFor(async () => !(await page.$('[data-testid="channels-settings"]')), { what: 'members closed' });
  });

  await s.step('a mention reaches Bea live: her bell and the channel\'s badge', async () => {
    await b.goto('/', { waitFor: SEL.tab });
    await openTab(b.page);
    await waitFor(async () => (await sideRow(b.page, 'harbour-festival')) != null, { what: "the channel in Bea's sidebar" });
    await page.click(SEL.composer);
    await page.type(SEL.composer, '@Bea');
    await page.waitForSelector('[data-testid="channels-mention-option"]', { visible: true });
    await page.keyboard.press('Tab');
    await page.type(SEL.composer, 'can you book the fireworks?');
    await page.keyboard.press('Enter');
    await waitMessage(page, 'book the fireworks');
    await waitFor(async () => (await sideRow(b.page, 'harbour-festival'))?.mentions === '1', { what: "Bea's mention badge" });
    // Her bell counts what she hasn't read: the channel she was added to and the mention (the note's share was read).
    await waitFor(
      async () => {
        const list = await seed.call('GET', '/api/v1/notifications', undefined, BEA);
        return list.items.some((n) => n.kind === 'mention' && !n.readAt) && (await badge(b)) === String(list.unreadCount);
      },
      { what: "Bea's bell counts the mention" },
    );
  });

  await s.step('a model asked in the channel replies in a thread; Bea sees it arrive', async () => {
    await b.goto(`/channels/${channel.id}`, { waitFor: SEL.title });
    await page.click(SEL.composer);
    await page.type(SEL.composer, 'Summary please @mo');
    await page.waitForSelector('[data-testid="channels-mention-list"]', { visible: true });
    await page.keyboard.press('Enter');
    await page.keyboard.press('Enter');
    const m = await waitMessage(page, 'Summary please @mock');
    await page.waitForSelector(SEL.thread, { visible: true });
    await waitFor(async () => (await replies(page)).some((r) => r.text.length > 20 && !r.pending), { timeout: 30000, what: 'the reply in the thread' });
    await waitFor(async () => (await seed.call('GET', `/api/v1/channels/${channel.id}/messages/${m.id}/replies`)).items.some((r) => r.status === 'complete'), { what: 'complete' });
    // Bea, in the channel, sees the thread's reply count; opening it shows the model's answer.
    const link = `[data-testid="channels-msg"][data-id="${m.id}"] [data-testid="channels-thread-link"]`;
    await waitFor(() => b.page.$eval(link, (e) => /1 reply/.test(e.innerText)).catch(() => false), { what: 'the reply count at Bea' });
    await b.page.click(link);
    await waitFor(async () => (await replies(b.page)).some((r) => r.text.length > 20 && !r.pending), { what: 'the reply at Bea' });
    await shots(s, SHOTS, 'collab-channel', {
      prepare: async () => {
        if (!(await page.$(SEL.thread))) {
          await page.waitForSelector(`[data-testid="channels-msg"][data-id="${m.id}"]`, { visible: true });
          await page.click(`[data-testid="channels-msg"][data-id="${m.id}"] [data-testid="channels-thread-link"]`);
          await page.waitForSelector(SEL.thread, { visible: true });
        }
      },
    });
    await axe(s, 'channel');
    await noSidewaysScroll(s, 'channel');
  });

  await s.step('Bea reads her notifications; the bell clears', async () => {
    await openPanel(b);
    const r = await rows(b);
    if (!r.some((x) => x.kind === 'mention' && /harbour-festival/.test(x.text))) throw new Error(`rows ${JSON.stringify(r)}`);
    const panelOpen = async () => {
      await b.page.waitForSelector('[data-testid="notifications-bell"]', { visible: true });
      if (!(await b.page.$('[data-testid="notifications-panel"]'))) await openPanel(b);
    };
    await shots(b, SHOTS, 'collab-notifications', { prepare: panelOpen });
    await panelOpen();
    await axe(b, 'notifications panel');
    await b.page.click('[data-testid="notifications-mark-all"]');
    await waitFor(async () => (await badge(b)) === null, { what: 'no badge' });
    const left = await seed.call('GET', '/api/v1/notifications', undefined, BEA);
    if (left.unreadCount !== 0) throw new Error(`unread ${left.unreadCount}`);
  });

  await b.close();
  for (const p of b.problems) s.problems.push({ ...p, step: `bea: ${p.step}` });
  await finish(s);
} catch (err) {
  if (b) {
    await b.close();
    for (const p of b.problems) s.problems.push({ ...p, step: `bea: ${p.step}` });
  }
  await finish(s, err);
}
