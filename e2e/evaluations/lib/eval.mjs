// Helpers shared by the evaluations e2e suites. Not a test itself: e2e.sh only runs e2e/evaluations/*.mjs.
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { waitFor } from '../../lib.mjs';

const HERE = path.dirname(fileURLToPath(import.meta.url));
/** Screenshots of this task: reports/ar-evaluations/ (override with ATRIUM_SHOTS). */
export const SHOTS = process.env.ATRIUM_SHOTS || path.resolve(HERE, '../../../reports/ar-evaluations');

export const sel = {
  ai: '[data-testid="message-assistant"]',
  up: '[data-testid="evaluations-up"]',
  down: '[data-testid="evaluations-down"]',
  dialog: '[data-testid="evaluations-dialog"]',
  save: '[data-testid="evaluations-save"]',
  remove: '[data-testid="evaluations-remove"]',
  done: '[data-testid="evaluations-skip"]',
  reveal: '[data-testid="evaluations-reveal"]',
  hidden: '[data-testid="evaluations-hidden"]',
};

/** The reply row with this message id. */
export const reply = (id) => `${sel.ai}[data-message-id="${id}"]`;

/** `aria-pressed` of the thumb `which` ('up' | 'down') on reply `id`, or null when it is not there. */
export const pressed = (page, id, which) =>
  page.$eval(`${reply(id)} [data-testid="evaluations-${which}"]`, (b) => b.getAttribute('aria-pressed')).catch(() => null);

/** Hover the reply (its actions show on hover) and click one of its controls. */
export async function clickIn(page, id, testid) {
  const row = await page.waitForSelector(reply(id), { visible: true });
  await row.hover();
  await page.waitForSelector(`${reply(id)} [data-testid="${testid}"]`, { visible: true });
  await page.click(`${reply(id)} [data-testid="${testid}"]`);
}

/** Wait until `pressed(page, id, which)` is `want` ('true' | 'false' | null). */
export const waitPressed = (page, id, which, want, what) =>
  waitFor(async () => (await pressed(page, id, which)) === want, { what: what || `${which} thumb ${want}` });

/** The chat owner's rating of a reply through the API, or null (404). */
export async function ratingOf(seed, chatId, messageId, as) {
  try {
    return await seed.call('GET', `/api/v1/chats/${chatId}/messages/${messageId}/rating`, undefined, as);
  } catch (e) {
    if (e.status === 404) return null;
    throw e;
  }
}

/** The messages of the active branch of a chat (API). */
export const thread = async (seed, chatId, as) => (await seed.call('GET', `/api/v1/chats/${chatId}/thread`, undefined, as)).items;

/** Text of an element, trimmed, or null. */
export const textOf = (page, s) => page.$eval(s, (e) => e.textContent.trim()).catch(() => null);
