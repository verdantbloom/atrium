// Helpers of the notifications suites.
import path from 'node:path';
import { waitFor } from '../lib.mjs';

export const SHOTS = path.join(path.dirname(new URL(import.meta.url).pathname), '..', '..', 'reports', 'ar-notifications-telemetry');

/** The bell's badge text, or null when there is none. */
export const badge = (s) => s.page.$eval('[data-testid="notifications-badge"]', (el) => el.textContent.trim()).catch(() => null);

/** The bell's accessible name ("Notifications, 3 unread"). */
export const bellLabel = (s) => s.page.$eval('[data-testid="notifications-bell"]', (el) => el.getAttribute('aria-label'));

export async function openPanel(s) {
  await s.page.click('[data-testid="notifications-bell"]');
  await s.page.waitForSelector('[data-testid="notifications-panel"]', { visible: true });
  await waitFor(() => s.page.$('[data-testid="notifications-panel"] [data-testid="notification"], [data-testid="notifications-empty"]'), { what: 'panel rows' });
}

/** The notification rows on screen (panel or page): id, kind, unread, count text, text. */
export const rows = (s) =>
  s.page.$$eval('[data-testid="notification"]', (els) =>
    els.map((el) => ({
      id: el.dataset.id,
      kind: el.dataset.kind,
      unread: el.dataset.unread,
      count: el.querySelector('[data-testid="notification-count"]')?.textContent ?? null,
      text: el.textContent,
    })),
  );
