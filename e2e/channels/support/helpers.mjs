// Helpers of the channels e2e suites (selectors are the feature's data-testids).
import { sleep, waitFor } from '../../lib.mjs';

export const SEL = {
  tab: '#side-tab-channels',
  sideRow: '[data-testid="channels-side-row"]',
  page: '[data-testid="channels-page"]',
  title: '[data-testid="channels-title"]',
  composer: '[data-testid="channels-composer"] [data-testid="channels-composer-input"]',
  threadComposer: '[data-testid="channels-thread-composer"] [data-testid="channels-composer-input"]',
  thread: '[data-testid="channels-thread"]',
  msg: '[data-testid="channels-msg"]',
};

/** Show the Channels sidebar tab (opens the drawer on phones). */
export async function openTab(page) {
  if (await page.$('[data-testid="drawer-open"]')) {
    const visible = await page.$eval('[data-testid="drawer-open"]', (e) => e.offsetParent !== null).catch(() => false);
    if (visible) {
      await page.click('[data-testid="drawer-open"]');
      await sleep(300);
    }
  }
  await page.waitForSelector(SEL.tab, { visible: true });
  await page.click(SEL.tab);
  await page.waitForSelector('[data-testid="channels-side"]', { visible: true });
}

/** Open a channel by URL and wait for its messages to load. */
export async function openChannel(s, id, query = '') {
  await s.goto(`/channels/${id}${query}`, { waitFor: SEL.title });
  await s.idle();
}

/** The messages of the main list (or of `scope`): `[{ id, author, text, pending, edited, deleted }]`. */
export async function messages(page, scope = '[data-testid="channels-list"]') {
  return page.$$eval(`${scope} > [data-testid="channels-msg"]`, (els) =>
    els.map((e) => ({
      id: e.getAttribute('data-id'),
      text: (e.querySelector('[data-testid="channels-msg-body"]')?.textContent || e.querySelector('.channels-msg-deleted')?.textContent || '').trim(),
      pending: e.classList.contains('channels-msg--pending'),
      edited: !!e.querySelector('[data-testid="channels-msg-edited"]'),
      deleted: !!e.querySelector('.channels-msg-deleted'),
      reactions: [...e.querySelectorAll('[data-testid="channels-reaction"]')].map((r) => ({
        emoji: r.getAttribute('data-emoji'),
        count: Number(r.querySelector('.channels-reaction-count').textContent),
        mine: r.getAttribute('aria-pressed') === 'true',
      })),
    })),
  );
}

export const replies = (page) => messages(page, '[data-testid="channels-replies"]');

/** Wait for a message containing `text` (in the main list or `scope`), sent (not pending); returns it. */
export async function waitMessage(page, text, { scope, timeout = 10000 } = {}) {
  return waitFor(
    async () => (await messages(page, scope)).find((m) => m.text.includes(text) && !m.pending),
    { timeout, what: `message "${text}"` },
  );
}

/** Type into a composer and send with Enter. */
export async function post(page, text, sel = SEL.composer) {
  await page.click(sel);
  await page.type(sel, text);
  await page.keyboard.press('Enter');
}

/** Hover a message so its actions show, then click one of them (`channels-msg-react`, `channels-msg-reply`, `channels-msg-menu`). */
export async function action(page, id, testId) {
  const m = `[data-testid="channels-msg"][data-id="${id}"]`;
  await page.hover(m);
  await page.waitForSelector(`${m} [data-testid="${testId}"]`, { visible: true });
  await page.click(`${m} [data-testid="${testId}"]`);
}

/**
 * A message's "More actions" menu item, chosen with the keyboard (focus and Enter): a toast in the corner may cover
 * the lower items of a menu opened near the bottom, and this also proves the menu works without a mouse.
 */
export async function menu(page, id, itemTestId) {
  await action(page, id, 'channels-msg-menu');
  const item = `[role="menu"] [data-testid="${itemTestId}"]`;
  await page.waitForSelector(item, { visible: true });
  await page.focus(item);
  await page.keyboard.press('Enter');
  await waitFor(async () => !(await page.$('[role="menu"]')), { what: 'menu closed' });
}

/** Menu items offered for a message. */
export async function menuItems(page, id) {
  await action(page, id, 'channels-msg-menu');
  await page.waitForSelector('[role="menu"]', { visible: true });
  const items = await page.$$eval('[role="menu"] [data-testid]', (els) => els.map((e) => e.getAttribute('data-testid')));
  await page.keyboard.press('Escape');
  await sleep(150);
  return items;
}

/** React with a quick emoji (the picker's first row) or any emoji / :shortcode: typed in. */
export async function react(page, id, emoji) {
  await action(page, id, 'channels-msg-react');
  await page.waitForSelector('[data-testid="channels-picker"]', { visible: true });
  const quick = await page.$(`[data-testid="channels-picker-emoji"][aria-label="React with ${emoji}"]`);
  if (quick) {
    await quick.click();
  } else {
    await page.type('.channels-picker-input', emoji);
    await page.keyboard.press('Enter');
  }
  await waitFor(async () => !(await page.$('[data-testid="channels-picker"]')), { what: 'picker closed' });
}

/** The sidebar row of a channel: `{ name, unread, mentions }` (or undefined). */
export async function sideRow(page, name) {
  const rows = await page.$$eval(SEL.sideRow, (els) =>
    els.map((e) => ({
      name: e.querySelector('.ui-list-row-text')?.textContent.trim(),
      unread: Number(e.querySelector('[data-testid="channels-unread-badge"]')?.firstChild?.textContent || 0),
      mentions: (e.querySelector('[data-testid="channels-mention-badge"]')?.firstChild?.textContent || '').replace('@', ''),
    })),
  );
  return rows.find((r) => r.name === name);
}

/** The text of the typing line (main or thread). */
export const typingText = (page, scope = '[data-testid="channels-page"] > .channels-main') =>
  page.$eval(`${scope} [data-testid="channels-typing"]`, (e) => e.textContent.trim()).catch(() => '');
