// Helpers of the telemetry suites.
import path from 'node:path';

export const SHOTS = path.join(path.dirname(new URL(import.meta.url).pathname), '..', '..', 'reports', 'ar-notifications-telemetry');

/** Choose `value` in the select inside `[data-testid=<testId>]`. */
export async function choose(s, testId, value) {
  await s.page.select(`[data-testid="${testId}"] select`, value);
}

/** The value text of a stat tile. */
export const tileValue = (s, testId) => s.page.$eval(`[data-testid="${testId}"] .telemetry-tile-value`, (e) => e.textContent).catch(() => null);
