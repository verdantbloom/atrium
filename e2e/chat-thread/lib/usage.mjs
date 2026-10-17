// Helpers of the conversation usage and context e2e files (chat-thread 6-8, telemetry, sidebar). Not a test itself.
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { waitFor } from '../../lib.mjs';

const HERE = path.dirname(fileURLToPath(import.meta.url));
/** Screenshots of this task: reports/ar-conv-usage/ (override with ATRIUM_SHOTS). */
export const USAGE_SHOTS = process.env.ATRIUM_SHOTS || path.resolve(HERE, '../../../reports/ar-conv-usage');
/** Failure screenshots go to a scratch folder, not the report. */
export const USAGE_FAILS = path.resolve(HERE, '../../../build/e2e-fail/ar-conv-usage');

/** Atrium's compact counts (core Format.count): 950, "1.2k", "18.4k", "3.4M". */
export function count(n) {
  const a = Math.abs(n);
  const trim = (x) => String(x).replace(/\.0$/, '');
  if (a < 1000) return String(n);
  if (a < 1_000_000) return `${trim(Math.round(n / 100) / 10)}k`;
  return `${trim(Math.round(n / 100_000) / 10)}M`;
}

/** The meter's short counts (ContextLogic.compact): 950, "1.2k", "41k", "262k", "1M". */
export function compact(n) {
  const trim = (x) => String(x).replace(/\.0$/, '');
  if (n < 1000) return String(n);
  if (n < 10_000) return `${trim(Math.round(n / 100) / 10)}k`;
  if (n < 999_500) return `${Math.round(n / 1000)}k`;
  return `${trim(Math.round(n / 100_000) / 10)}M`;
}

/** Atrium's costs (core Format.cost): "$0.042", "$1.24", "$0.0031", "EUR 12.30". */
export function cost(micros, currency) {
  const v = micros / 1_000_000;
  const digits = v !== 0 && Math.abs(v) < 0.01 ? 4 : Math.abs(v) < 1 ? 3 : 2;
  const text = Math.abs(v).toFixed(digits);
  const sign = v < 0 ? '-' : '';
  return !currency || currency === 'USD' ? `$${sign}${text}` : `${currency} ${sign}${text}`;
}

/** The chip's text for a `usageSummary` (ConversationUsageText.chip). */
export function chipText(u) {
  const tokens = `${count(u.totalTokens)} tokens`;
  if (u.costMicros == null) return tokens;
  return `${tokens} · ${u.costComplete ? '' : '~'}${cost(u.costMicros, u.currency)}`;
}

export const chipSel = '[data-testid="chat-usage-chip"]';

/** The chip's text (null when it is not shown). */
export const chip = (page) => page.$eval(`${chipSel} .telemetry-chip-text`, (e) => e.textContent.trim()).catch(() => null);

/**
 * Wait until the chat's usage stops changing (titles, tags and follow-ups are written after the reply, and records
 * reach the totals within a second): the same `usageSummary` for `quiet` ms.
 */
export async function settled(seed, chatId, as, { quiet = 1500, timeout = 30000 } = {}) {
  let last = '';
  let since = Date.now();
  return waitFor(
    async () => {
      const u = (await seed.call('GET', `/api/v1/chats/${chatId}`, undefined, as)).usageSummary;
      const key = JSON.stringify(u);
      if (key !== last) {
        last = key;
        since = Date.now();
        return null;
      }
      return Date.now() - since >= quiet ? u : null;
    },
    { timeout, interval: 250, what: 'the chat usage to settle' },
  );
}

/** Wait until the chip shows what the server's `usageSummary` of `chatId` says, once it settled; returns it. */
export async function chipMatches(s, seed, chatId, as, { timeout = 20000 } = {}) {
  await settled(seed, chatId, as);
  let last = null;
  let shown = null;
  try {
    return await waitFor(
      async () => {
        last = (await seed.call('GET', `/api/v1/chats/${chatId}`, undefined, as)).usageSummary;
        shown = await chip(s.page);
        return shown === chipText(last) ? last : null;
      },
      { timeout, interval: 300, what: 'the chip to match the server' },
    );
  } catch (e) {
    throw new Error(`${e.message}: chip "${shown}", server ${JSON.stringify(last)}`);
  }
}

/** Rows of one table of the usage panel (`conv-by-model`, `conv-by-kind`, `conv-by-message`): name and cells. */
export const panelRows = (page, testid) =>
  page.$$eval(`[data-testid="${testid}"] tbody tr`, (rows) =>
    rows.map((r) => ({ key: r.dataset.key, name: r.querySelector('th').textContent.trim(), cells: [...r.querySelectorAll('td')].map((td) => td.textContent.trim()) })),
  );

/** "12,345" as the panel writes exact counts. */
export const exact = (n) => n.toLocaleString('en-US');

/** The meter's total (its `data-total`) and its text. */
export const meter = (page) =>
  page.$eval('[data-testid="context-meter"]', (e) => ({ total: Number(e.dataset.total), level: e.dataset.level, text: e.querySelector('[data-testid="context-meter-text"]').textContent.trim() }));

/**
 * Open the meter's breakdown with the keyboard (pinned open, so its switch can be used; a toast near the composer may
 * cover the button for a mouse).
 */
export async function openMeter(page) {
  const open = await page.$('[data-testid="context-breakdown"]');
  if (!open) {
    await page.focus('[data-testid="context-meter"]');
    await page.keyboard.press('Enter');
  }
  await page.waitForSelector('[data-testid="context-breakdown"]', { visible: true });
}

/** The breakdown's parts by `data-part` (numbers). */
export const parts = (page) =>
  page.$$eval('[data-testid="context-breakdown"] [data-part]', (els) => Object.fromEntries(els.map((e) => [e.dataset.part, Number(e.querySelector('dd').textContent.replace(/,/g, ''))])));
