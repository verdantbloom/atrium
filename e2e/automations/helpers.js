// Shared helpers of the automations e2e files (a .js module, so scripts/e2e.sh, which runs *.mjs, does not run it).
import { waitFor, sleep } from '../lib.mjs';

export const SHOTS = 'reports/ar-automations';

/** Set an input's value the way React notices (date-time inputs can't be typed into reliably). */
export async function fill(s, sel, value, page = s.page) {
  await page.waitForSelector(sel, { visible: true });
  await page.$eval(
    sel,
    (el, v) => {
      const proto = el.tagName === 'TEXTAREA' ? HTMLTextAreaElement.prototype : HTMLInputElement.prototype;
      Object.getOwnPropertyDescriptor(proto, 'value').set.call(el, v);
      el.dispatchEvent(new Event('input', { bubbles: true }));
    },
    value,
  );
}

/** Pick an option of a native select by value. */
export async function choose(s, sel, value, page = s.page) {
  await page.waitForSelector(sel, { visible: true });
  await page.select(sel, value);
}

/** Text of every element matching `sel`. */
export const texts = (s, sel, page = s.page) => page.$$eval(sel, (els) => els.map((e) => e.textContent.trim()));

/** Wait for a toast whose text matches `re`. */
export async function toast(s, re, page = s.page) {
  return waitFor(
    async () => (await page.$$eval('.ui-toast, [role="status"], [role="alert"]', (els) => els.map((e) => e.textContent))).find((t) => re.test(t)),
    { what: `toast ${re}` },
  );
}

/** The local wall-clock reading `YYYY-MM-DDTHH:mm` of an instant in an IANA zone. */
export function localIn(ms, tz) {
  const parts = Object.fromEntries(
    new Intl.DateTimeFormat('en-US', { timeZone: tz, hourCycle: 'h23', year: 'numeric', month: '2-digit', day: '2-digit', hour: '2-digit', minute: '2-digit' })
      .formatToParts(new Date(ms))
      .map((p) => [p.type, p.value]),
  );
  return `${parts.year}-${parts.month}-${parts.day}T${parts.hour}:${parts.minute}`;
}

/** The weekday (0 = Sunday) of an instant in an IANA zone. */
export function weekdayIn(ms, tz) {
  const d = localIn(ms, tz).slice(0, 10);
  return new Date(`${d}T12:00:00Z`).getUTCDay();
}

/** "Thu Oct 15, 2026 · 08:30" inside a longer text. */
export const whenOf = (text) => /[A-Z][a-z]{2} [A-Z][a-z]{2} \d{1,2}, \d{4} · \d{2}:\d{2}/.exec(text || '')?.[0] ?? null;

/** The automations of a user through the API. */
export async function automations(seed, as) {
  return (await seed.call('GET', '/api/v1/automations?limit=100', undefined, as)).items;
}

/** Create an automation through the API (test setup), as `as`. */
export async function seedAutomation(seed, fields = {}, as) {
  return seed.call(
    'POST',
    '/api/v1/automations',
    {
      name: 'Seeded',
      prompt: 'Say hello',
      modelId: 'mock',
      schedule: { kind: 'rrule', rrule: 'FREQ=DAILY', start: '2026-10-14T09:00' },
      timezone: 'UTC',
      ...fields,
    },
    as,
  );
}

/** Wait until a run of the automation reaches one of `statuses` (API). */
export async function waitRunStatus(seed, automationId, runId, statuses, as, timeout = 60000) {
  return waitFor(
    async () => {
      const r = await seed.call('GET', `/api/v1/automations/${automationId}/runs/${runId}`, undefined, as);
      return statuses.includes(r.status) ? r : null;
    },
    { timeout, interval: 250, what: `run ${runId} to be ${statuses.join('/')}` },
  );
}

/** Statuses of the run rows on the automation page, newest first. */
export const runRowStatuses = (s, page = s.page) => page.$$eval('[data-testid="automation-run-row"]', (els) => els.map((e) => e.dataset.status));

export { sleep };
