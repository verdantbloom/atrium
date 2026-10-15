// E2E: the share dialog and Settings → Shared links on Atrium API v1 (the admin shares): create a link (SHARE-1), copy
// it, add people and groups, switch the audience (grants kept), set and clear an expiry, update the snapshot
// (SHARE-2), the command palette, a new address for a link whose address is no longer shown (SHARE-24), an empty chat
// (SHARE-17), the links list (search, sort; SHARE-10), delete one from the dialog and from the list (SHARE-11), delete
// all (SHARE-12, nobody else's). The server shows a link's token only in the answers that make one (sharing.md Rule 2).
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { launch, signIn, shots, axe, noSidewaysScroll, finish, seeder, waitFor, retype, waitStill, sleep } from '../lib.mjs';

const HERE = path.dirname(fileURLToPath(import.meta.url));
const SHOTS = process.env.ATRIUM_SHOTS || path.resolve(HERE, '../../reports/ar-sidebar-share');
const s = await launch(process.argv[2], { tag: 'share-dialog', out: SHOTS });
const { page } = s;

const seed = await seeder(s.BASE);
await seed.shareModels();
const bob = await seed.user({ name: 'Bob Reader' });
const other = await seed.user({ name: 'Olive Other' });
const finance = await seed.group({ name: 'Finance', memberIds: [bob.id] });
const chat = await seed.chat({ title: 'Q3 budget', message: 'Plan the Q3 budget' });
const zeta = await seed.chat({ title: 'Zeta notes', message: 'Notes please' });
const empty = await seed.chat({ title: 'Nothing yet' });
const linkOf = (chatId) => seed.call('GET', `/api/v1/chats/${chatId}/share`);
// Olive's own link must survive "delete all".
const oliveChat = await seed.chat({ title: 'Olive chat', message: 'Hello' }, other);
const oliveLink = await seed.call('POST', `/api/v1/chats/${oliveChat.id}/share`, {}, other);

const DIALOG = '[data-testid="share-dialog"]';
async function openDialog(chatId) {
  if (!(await page.$(DIALOG))) {
    if (!new URL(page.url()).pathname.endsWith(chatId)) await s.goto(`/c/${chatId}`, { waitFor: '[data-testid="share-open"]' });
    await page.click('[data-testid="share-open"]');
  }
  await page.waitForSelector(`${DIALOG} [data-testid="share-dialog-body"]`, { visible: true });
}
const audience = () => page.$eval(`${DIALOG} input[type="radio"]:checked`, (e) => e.dataset.testid);
const grantNames = () => page.$$eval('[data-testid="share-grant"]', (els) => els.map((e) => e.innerText.trim()));
async function addPrincipal(query, kind) {
  await retype(s, '#share-people-search', query);
  const sel = `[data-testid="share-add-person"][data-kind="${kind}"]`;
  await page.waitForSelector(sel, { visible: true });
  await page.click(sel);
}

try {
  await s.step('sign in', () => signIn(s));

  let link;
  await s.step('SHARE-1: a chat without a link offers to create one; create it', async () => {
    s.expectHttp(404, new RegExp(`^/api/v1/chats/${chat.id}/share$`), 'GET');
    await openDialog(chat.id);
    await page.waitForSelector('[data-testid="share-create"]', { visible: true });
    const created = page.waitForResponse((r) => r.request().method() === 'POST' && new URL(r.url()).pathname === `/api/v1/chats/${chat.id}/share`);
    await page.click('[data-testid="share-create"]');
    await page.waitForSelector('[data-testid="share-link"]', { visible: true });
    link = await (await created).json();
    const read = await linkOf(chat.id);
    if (read.id !== link.id || read.token !== null || read.url !== null) throw new Error(`a read carries the token: ${JSON.stringify(read)}`);
    const shown = await page.$eval('[data-testid="share-link"]', (e) => e.value);
    if (shown !== link.url || !/\/s\/[A-Za-z0-9_-]{22}$/.test(shown)) throw new Error(`link: ${shown}`);
    if ((await audience()) !== 'share-audience-people') throw new Error(`audience: ${await audience()}`);
    const meta = await page.$eval('[data-testid="share-snapshot"]', (e) => e.innerText);
    if (!/2 messages/.test(meta)) throw new Error(`snapshot: ${meta}`);
    // The focus moved on to "Copy link".
    await waitFor(() => page.evaluate(() => document.activeElement?.dataset?.testid === 'share-copy'), { what: 'focus on Copy link' });
  });

  await s.step('copy the link', async () => {
    await page.click('[data-testid="share-copy"]');
    await waitFor(() => page.evaluate(() => /Link copied/.test(document.body.innerText)), { what: 'copied toast' });
  });

  await s.step('people and groups: add Bob and Finance, remove Finance', async () => {
    await addPrincipal('Bob', 'user');
    await waitFor(async () => (await grantNames()).join('|') === 'Bob Reader', { what: 'Bob chip' });
    await addPrincipal('Fin', 'group');
    await waitFor(async () => (await grantNames()).join('|') === 'Bob Reader|Finance', { what: 'Finance chip' });
    const grants = (await linkOf(chat.id)).grants.map((g) => `${g.principalType}:${g.principalId}`).sort();
    if (grants.join() !== [`group:${finance.id}`, `user:${bob.id}`].sort().join()) throw new Error(`grants: ${grants}`);
    await sleep(400);
    await axe(s, 'share dialog');
    await shots(s, SHOTS, 'share-dialog', {
      prepare: async () => {
        await openDialog(chat.id);
        await page.waitForSelector('[data-testid="share-grant"]', { visible: true });
        await waitStill(s, DIALOG);
      },
    });
    await openDialog(chat.id);
    await page.click('[data-testid="share-grant"]:nth-child(2) .ui-chip-remove');
    await waitFor(async () => (await grantNames()).join('|') === 'Bob Reader', { what: 'Finance removed' });
    await waitFor(async () => (await linkOf(chat.id)).grants.length === 1, { what: 'one grant on the server' });
  });

  await s.step('audience: everyone signed in, anyone, back to people (grants kept)', async () => {
    await page.click('[data-testid="share-audience-signed_in"]');
    await waitFor(async () => (await linkOf(chat.id)).audience === 'signed_in', { what: 'signed_in on the server' });
    await page.waitForSelector('#share-people-search', { hidden: true });
    await waitFor(() => page.$eval(DIALOG, (e) => /keep access if you go back/.test(e.innerText)), { what: 'grants-kept hint' });
    await page.click('[data-testid="share-audience-public"]');
    await waitFor(async () => (await linkOf(chat.id)).audience === 'public', { what: 'public on the server' });
    await page.click('[data-testid="share-audience-people"]');
    await waitFor(async () => (await linkOf(chat.id)).audience === 'people', { what: 'people again' });
    await waitFor(async () => (await grantNames()).join('|') === 'Bob Reader', { what: 'Bob kept' });
  });

  await s.step('expiry: 7 days, then never', async () => {
    await page.select('#share-expiry', 'Week');
    const l = await waitFor(async () => {
      const x = await linkOf(chat.id);
      return x.expiresAt ? x : null;
    }, { what: 'expiresAt on the server' });
    const days = (Date.parse(l.expiresAt) - Date.now()) / 86400000;
    if (days < 6.9 || days > 7.1) throw new Error(`expires in ${days} days`);
    await waitFor(() => page.$eval(DIALOG, (e) => /Expires /.test(e.innerText)), { what: 'expiry shown' });
    await page.select('#share-expiry', 'Never');
    await waitFor(async () => (await linkOf(chat.id)).expiresAt === null, { what: 'expiry cleared' });
  });

  await s.step('SHARE-2: update the link with the newer messages (same address)', async () => {
    await seed.send(chat.id, 'And Q4?');
    await page.click('[data-testid="share-update"]');
    await waitFor(() => page.$eval('[data-testid="share-snapshot"]', (e) => /4 messages/.test(e.innerText)), { what: '4 messages' });
    const l = await linkOf(chat.id);
    if (l.id !== link.id || l.messageCount !== 4) throw new Error(`after refresh: ${l.id} ${l.messageCount}`);
    // The dialog keeps the address it was given (unless the phone screenshot reloaded the page: then it has none).
    const shownNow = await page.$eval('[data-testid="share-link"]', (e) => e.value).catch(() => null);
    if (shownNow !== null && shownNow !== link.url) throw new Error(`address after the update: ${shownNow}`);
    if (Date.parse(l.snapshotAt) <= Date.parse(link.snapshotAt)) throw new Error('snapshotAt did not move');
    const shared = await seed.call('GET', `/api/v1/shared/${link.token}`);
    if (shared.messages.length !== 4) throw new Error(`shared reads ${shared.messages.length} messages`);
    await page.keyboard.press('Escape');
    await page.waitForSelector(DIALOG, { hidden: true });
    // The focus goes back to the share button.
    await waitFor(() => page.evaluate(() => document.activeElement?.dataset?.testid === 'share-open'), { what: 'focus back on Share' });
  });

  await s.step('the command palette opens the dialog', async () => {
    await page.keyboard.down('Control');
    await page.keyboard.press('/');
    await page.keyboard.up('Control');
    await page.waitForSelector('[data-testid="command-palette"]', { visible: true });
    await page.keyboard.type('Share this chat');
    await page.keyboard.press('Enter');
    // Opened again, the dialog no longer knows the address (only its hash is stored).
    await page.waitForSelector(`${DIALOG} [data-testid="share-address-hidden"]`, { visible: true });
    if (await page.$(`${DIALOG} [data-testid="share-copy"]`)) throw new Error('Copy link without an address');
  });

  await s.step('SHARE-24: a new address; the old one stops working, who can open it stays', async () => {
    await sleep(400);
    await axe(s, 'share dialog, address not shown');
    await shots(s, SHOTS, 'share-dialog-new-address', {
      prepare: async () => {
        await openDialog(chat.id);
        await page.waitForSelector(`${DIALOG} [data-testid="share-address-hidden"]`, { visible: true });
        await waitStill(s, DIALOG);
      },
    });
    await openDialog(chat.id);
    const before = await linkOf(chat.id);
    const renewed = page.waitForResponse((r) => r.request().method() === 'POST' && new URL(r.url()).pathname === `/api/v1/share-links/${link.id}/token`);
    await page.click('[data-testid="share-new-address"]');
    const next = await (await renewed).json();
    await page.waitForSelector(`${DIALOG} [data-testid="share-link"]`, { visible: true });
    const shown = await page.$eval('[data-testid="share-link"]', (e) => e.value);
    if (shown !== next.url || next.token === link.token || !/\/s\/[A-Za-z0-9_-]{22}$/.test(shown)) throw new Error(`new address: ${shown}`);
    await waitFor(() => page.evaluate(() => document.activeElement?.dataset?.testid === 'share-copy'), { what: 'focus on Copy link' });
    await seed.call('GET', `/api/v1/shared/${link.token}`).then(
      () => {
        throw new Error('the old address still works');
      },
      (e) => {
        if (e.status !== 404) throw e;
      },
    );
    const after = await linkOf(chat.id);
    if (after.audience !== before.audience || JSON.stringify(after.grants) !== JSON.stringify(before.grants)) throw new Error('access changed');
    if ((await seed.call('GET', `/api/v1/shared/${next.token}`)).messages.length !== 4) throw new Error('new address');
    link = next;
    await page.keyboard.press('Escape');
    await page.waitForSelector(DIALOG, { hidden: true });
  });

  await s.step('SHARE-17: an empty chat cannot be shared, said in our words', async () => {
    s.expectHttp(404, new RegExp(`^/api/v1/chats/${empty.id}/share$`), 'GET');
    s.expectHttp(409, new RegExp(`^/api/v1/chats/${empty.id}/share$`), 'POST');
    await openDialog(empty.id);
    await page.click('[data-testid="share-create"]');
    await waitFor(() => page.$eval('[data-testid="share-notice"]', (e) => /no messages to share yet/.test(e.innerText)).catch(() => false), { what: 'empty notice' });
    await page.keyboard.press('Escape');
  });

  let zLink;
  await s.step('SHARE-10: Settings → Shared links lists the links, newest first on request', async () => {
    zLink = await seed.call('POST', `/api/v1/chats/${zeta.id}/share`, {});
    // A row's title opens its chat: listed links carry no address.
    const chats = () => page.$$eval('[data-testid="shared-row"] .share-row-title', (els) => els.map((e) => e.getAttribute('href').slice(3)));
    await s.goto('/settings/shared', { waitFor: '[data-testid="shared-row"]' });
    await waitFor(async () => (await chats()).length === 2, { what: 'two links (not Olive’s)' });
    await shots(s, SHOTS, 'shared-links');
    await sleep(400);
    await axe(s, 'shared links');
    await noSidewaysScroll(s, 'shared links');
    await page.select('[data-testid="shared-links"] select', 'Created');
    await waitFor(async () => (await chats()).join('|') === `${zeta.id}|${chat.id}`, { what: 'newest first' });
    // Each row: audience, message count, and its chat's share settings.
    const text = await page.$eval('[data-testid="shared-row"]', (e) => e.innerText);
    if (!/Only people you add/.test(text) || !/messages/.test(text)) throw new Error(`row: ${text}`);
  });

  // Formerly backend gap ar-sidebar-share-1, fixed by atrium-server (reports/as-fix-gaps-2.md).
  await s.step('SHARE-10: the links list searches and sorts by title', async () => {
    const rows = () => page.$$eval('[data-testid="shared-row"] .share-row-title', (els) => els.map((e) => e.textContent));
    await waitFor(async () => (await rows()).sort().join('|') === 'Q3 budget|Zeta notes', { what: 'titles' });
    await page.type('#shared-search', 'budget');
    await waitFor(async () => (await rows()).join('|') === 'Q3 budget', { what: 'search' });
    await retype(s, '#shared-search', 'x');
    await sleep(350);
    await page.$eval('#shared-search', (e) => e.select());
    await page.keyboard.press('Backspace');
    await waitFor(async () => (await rows()).length === 2, { what: 'both again' });
    await page.select('[data-testid="shared-links"] select', 'Title');
    await waitFor(async () => (await rows()).join('|') === 'Q3 budget|Zeta notes', { what: 'title order' });
  });

  await s.step('a row opens its chat with the share dialog', async () => {
    await page.click(`[data-testid="shared-row"]:has(a[href="/c/${chat.id}"]) [data-testid="shared-open-chat"]`);
    await page.waitForSelector(`${DIALOG} [data-testid="share-address-hidden"]`, { visible: true });
    if (!new URL(page.url()).pathname.endsWith(chat.id)) throw new Error(`at ${page.url()}`);
    await page.keyboard.press('Escape');
    await page.waitForSelector(DIALOG, { hidden: true });
    await s.goto('/settings/shared', { waitFor: '[data-testid="shared-row"]' });
  });

  await s.step('SHARE-11: delete a link from the list; its address stops working', async () => {
    const zl = zLink;
    await page.click(`[data-testid="shared-row"]:has(a[href="/c/${zeta.id}"]) [data-testid="shared-delete"]`);
    await page.click('[data-testid="confirm-dialog-confirm"]');
    await waitFor(async () => (await page.$$('[data-testid="shared-row"]')).length === 1, { what: 'one row left' });
    await waitFor(async () => seed.call('GET', `/api/v1/shared/${zl.token}`).then(() => false, (e) => e.status === 404), { what: 'token 404' });
  });

  await s.step('delete a link from the dialog', async () => {
    s.expectHttp(404, new RegExp(`^/api/v1/chats/${zeta.id}/share$`), 'GET');
    await seed.call('POST', `/api/v1/chats/${zeta.id}/share`, {});
    await openDialog(zeta.id);
    await page.click('[data-testid="share-delete"]');
    await page.click('[data-testid="share-delete-confirm"]');
    await page.waitForSelector('[data-testid="share-create"]', { visible: true });
    await waitFor(async () => linkOf(zeta.id).then(() => false, (e) => e.status === 404), { what: 'link gone' });
    await page.keyboard.press('Escape');
  });

  await s.step('SHARE-12: delete all links (nobody else’s)', async () => {
    await s.goto('/settings/shared', { waitFor: '[data-testid="shared-row"]' });
    await page.click('[data-testid="shared-delete-all"]');
    await page.click('[data-testid="confirm-dialog-confirm"]');
    await page.waitForSelector('[data-testid="shared-row"]', { hidden: true });
    await waitFor(() => page.$eval('[data-testid="shared-links"]', (e) => /No shared links yet/.test(e.innerText)), { what: 'empty list' });
    await seed.call('GET', `/api/v1/shared/${oliveLink.token}`, undefined, other);
  });
} catch (err) {
  await finish(s, err);
}
await finish(s);
