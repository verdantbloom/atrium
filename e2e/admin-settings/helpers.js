// Steps shared by the admin-settings e2e files (a .js module, so scripts/e2e.sh does not run it as a test).
import { waitFor } from '../lib.mjs';
import { click, expectToast } from '../admin-users-groups/helpers.js';

export * from '../admin-users-groups/helpers.js';

/** Open a settings section by URL (a full load) and wait until its forms have loaded. */
export async function openSection(s, id) {
  await s.goto(id === 'general' ? '/admin/settings' : `/admin/settings?section=${id}`, { waitFor: `[data-testid="as-panel-${id}"]` });
  await waitFor(() => s.page.$eval(`[data-testid="as-panel-${id}"]`, (p) => !p.querySelector('[aria-busy="true"], .ui-skeleton')).catch(() => false), {
    what: `section ${id} loaded`,
  });
  await s.idle();
}

/** Save the form `id` (its save bar) and wait for "Settings saved". */
export async function save(s, id) {
  await waitFor(() => s.page.$eval(`[data-testid="as-${id}-save"]`, (b) => !b.disabled), { what: `${id} has changes` });
  const answered = s.page.waitForResponse((r) => r.request().method() === 'PATCH' && r.url().includes('/api/v1/admin/settings/'), { timeout: 30000 });
  await click(s, `[data-testid="as-${id}-save"]`);
  const r = await answered;
  if (r.status() !== 200) throw new Error(`saving ${id}: HTTP ${r.status()}`);
  await expectToast(s, /Settings saved/);
  await waitFor(() => s.page.$eval(`[data-testid="as-${id}-save"]`, (b) => b.disabled), { what: `${id} saved` });
}

/** The form-level error of form `id`, once shown. */
export async function formError(s, id, re) {
  await waitFor(() => s.page.$eval(`[data-testid="as-${id}-error"]`, (e, src) => new RegExp(src).test(e.innerText), re.source).catch(() => false), {
    what: `${id} error ${re}`,
  });
}

/** The error under field `#fieldId`. */
export const fieldError = (s, fieldId) => s.page.$eval(`#${fieldId}-err`, (e) => e.innerText).catch(() => null);
