// Admin › Settings › General on Atrium API v1: the defaults of a fresh server, a feature switch and what it does,
// the public URL rules, nothing to save without changes, a change made elsewhere (live and 412), the unsaved-changes
// guard between sections.
//
//   node e2e/admin-settings/1-general.mjs http://127.0.0.1:22460
import { axe, finish, launch, noSidewaysScroll, seeder, shots, signIn, waitFor } from '../lib.mjs';
import { SHOTS, click, expectText, fieldError, fill, formError, gone, openSection, save, setSwitch, switchState, valueOf } from './helpers.js';

const s = await launch(process.argv[2], { tag: 'admin-general', out: SHOTS });
const { page } = s;
const FORM = '[data-testid="as-general-form"]';

try {
  const seed = await seeder(s.BASE);
  const user = await seed.user({ name: 'Una User' });
  const publicUrl = (await seed.call('GET', '/api/v1/admin/settings/general')).publicUrl;
  await signIn(s);

  await s.step('ADMIN-2 a fresh server: Atrium, English, channels and personal webhooks off, the rest on', async () => {
    await openSection(s, 'general');
    if ((await valueOf(s, 'as-general-instancename')) !== 'Atrium') throw new Error('instance name');
    if ((await valueOf(s, 'as-general-defaultlocale')) !== 'en') throw new Error('locale');
    for (const [name, on] of [['Projects', true], ['Notes', true], ['Channels', false], ['Memories', true], ['Personal webhooks', false]]) {
      if ((await switchState(s, FORM, name)) !== on) throw new Error(`${name} should be ${on}`);
    }
    if (!(await page.$eval('[data-testid="as-general-save"]', (b) => b.disabled))) throw new Error('ADMIN-6: Save is enabled without changes');
    await shots(s, SHOTS, 'admin-settings-general');
    await axe(s, 'general');
    await noSidewaysScroll(s, 'general');
  });

  await s.step('ADMIN-3 / ADMIN-40 turning notes off: the API refuses notes, the instance says so, live events', async () => {
    const since = Date.now();
    await setSwitch(s, FORM, 'Notes', false);
    await save(s, 'general');
    const st = await seed.call('GET', '/api/v1/admin/settings/general');
    if (st.notesEnabled !== false || st.version !== 1) throw new Error(JSON.stringify(st));
    const refused = await seed.call('GET', '/api/v1/notes', undefined, user).then(() => null, (e) => e);
    if (refused?.status !== 403 || refused.code !== 'feature_disabled' || refused.problem.feature !== 'notes') throw new Error(`GET /notes: ${refused?.status} ${refused?.code}`);
    const instance = await (await fetch(`${s.BASE}/api/v1/instance`)).json();
    if (instance.features.notes !== false) throw new Error('instance still reports notes');
    const changed = await s.frame((f) => f.event === 'instance.changed' && f.data?.section === 'general', { since });
    if (JSON.stringify(changed.data.fields) !== '["features.notes"]') throw new Error(`instance.changed fields ${JSON.stringify(changed.data.fields)}`);
    await s.frame((f) => f.event === 'settings.changed' && f.data?.section === 'general' && f.topic === 'admin', { since });
    await setSwitch(s, FORM, 'Notes', true);
    await save(s, 'general');
  });

  await s.step('ADMIN-5 the public URL: a trailing slash is dropped; other schemes and queries are refused', async () => {
    await fill(s, 'as-general-publicurl', 'ftp://x');
    await click(s, '[data-testid="as-general-save"]');
    await waitFor(async () => /http:\/\/ or https:\/\//.test((await fieldError(s, 'as-general-publicurl')) || ''), { what: 'client check' });
    s.expectHttp(422, /^\/api\/v1\/admin\/settings\/general$/, 'PATCH');
    await fill(s, 'as-general-publicurl', 'https://chat.example.com/?a=1');
    await click(s, '[data-testid="as-general-save"]');
    await waitFor(async () => !!(await fieldError(s, 'as-general-publicurl')), { what: 'server field error' });
    // the server's own address with a slash: the rule is checked without changing the page's origin (ar-admin-2)
    await fill(s, 'as-general-publicurl', `${publicUrl}/`);
    await save(s, 'general');
    await waitFor(async () => (await valueOf(s, 'as-general-publicurl')) === publicUrl, { what: 'stored without the slash' });
    const stored = (await seed.call('GET', '/api/v1/admin/settings/general')).publicUrl;
    if (stored !== publicUrl) throw new Error(`stored ${stored}`);
  });

  // BACKEND-GAP ar-admin-2: after the stored public URL changes, atrium-server refuses the origin of
  // ATRIUM_PUBLIC_URL (403 csrf_rejected), so the admin's own browser is locked out. Re-enable when fixed.
  const BACKEND_GAP_AR_ADMIN_2 = true;
  if (!BACKEND_GAP_AR_ADMIN_2) {
    await s.step("G2 the server's own address keeps working after the public URL changes", async () => {
      await fill(s, 'as-general-publicurl', 'https://chat.example.com');
      await save(s, 'general');
      await fill(s, 'as-general-publicurl', publicUrl);
      await save(s, 'general');
    });
  } else {
    console.error(`[${s.tag}] skipped: "G2 the server's own address keeps working after the public URL changes" (BACKEND-GAP ar-admin-2)`);
  }

  await s.step('a change saved elsewhere reloads an untouched form (settings.changed)', async () => {
    const v = (await seed.call('GET', '/api/v1/admin/settings/general')).version;
    await seed.call('PATCH', '/api/v1/admin/settings/general', { instanceName: 'Atrium Labs' }, undefined, { headers: { 'If-Match': `"${v}"` } });
    await waitFor(async () => (await valueOf(s, 'as-general-instancename')) === 'Atrium Labs', { timeout: 10000, what: 'live reload' });
  });

  await s.step('ADMIN-7 editing while someone else saves: told at once; saving is refused (412) until reloaded', async () => {
    s.expectHttp(412, /^\/api\/v1\/admin\/settings\/general$/, 'PATCH');
    await fill(s, 'as-general-instancename', 'My name');
    const v = (await seed.call('GET', '/api/v1/admin/settings/general')).version;
    await seed.call('PATCH', '/api/v1/admin/settings/general', { defaultLocale: 'de' }, undefined, { headers: { 'If-Match': `"${v}"` } });
    await page.waitForSelector('[data-testid="as-general-stale"]', { timeout: 10000 });
    await click(s, '[data-testid="as-general-save"]');
    await formError(s, 'general', /Someone else changed these settings/);
    await click(s, '[data-testid="as-general-reload"]');
    await waitFor(async () => (await valueOf(s, 'as-general-defaultlocale')) === 'de' && (await valueOf(s, 'as-general-instancename')) === 'Atrium Labs', { what: 'reloaded' });
    await gone(s, '[data-testid="as-general-stale"]');
  });

  await s.step('leaving a section with unsaved changes asks first', async () => {
    await fill(s, 'as-general-instancename', 'Not saved');
    await click(s, '#as-tab-interface');
    await page.waitForSelector('[data-testid="confirm-dialog-confirm"]', { visible: true });
    await page.keyboard.press('Escape');
    await gone(s, '[data-testid="confirm-dialog-confirm"]');
    if ((await valueOf(s, 'as-general-instancename')) !== 'Not saved') throw new Error('the edit was lost');
    await click(s, '#as-tab-interface');
    await click(s, '[data-testid="confirm-dialog-confirm"]');
    await page.waitForSelector('[data-testid="as-panel-interface"]');
    await expectText(s, /Prompt suggestions/);
    if ((await seed.call('GET', '/api/v1/admin/settings/general')).instanceName !== 'Atrium Labs') throw new Error('discarded edit was saved');
  });
} catch (e) {
  await finish(s, e);
}
await finish(s);
