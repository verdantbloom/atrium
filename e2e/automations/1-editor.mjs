// Automations: the list, the editor (prompt, model, schedule presets, custom RRULE, time zone, live preview, delivery),
// saving, the automation page, editing (schedule replaced as a whole, conflicts), turning on and off.
// Criteria: AUTO-1, AUTO-3, AUTO-4, AUTO-5, AUTO-7, AUTO-9, AUTO-12, AUTO-13.
import { launch, signIn, shots, axe, noSidewaysScroll, finish, seeder, waitFor, waitPath, retype, clickText } from '../lib.mjs';
import { SHOTS, fill, choose, texts, toast, localIn, weekdayIn, whenOf, automations, seedAutomation } from './helpers.mjs';

const s = await launch(process.argv[2], { tag: 'automations-editor', out: SHOTS });
const { page } = s;

/** The preview's lines once it has settled (or its error text). */
async function preview() {
  await waitFor(async () => !(await page.$('.automations-preview-loading')), { what: 'preview settled' });
  return waitFor(
    async () => {
      const items = await texts(s, '.automations-preview-list li');
      if (items.length) return { items };
      const err = await page.$eval('[data-testid="automation-preview-error"]', (e) => e.textContent).catch(() => null);
      return err ? { error: err } : null;
    },
    { what: 'preview result' },
  );
}

/** Wait for the preview to show a result matching `pred`. */
const previewWhere = (pred, what) => waitFor(async () => {
  const p = await preview().catch(() => null);
  return p && pred(p) ? p : null;
}, { what, timeout: 20000 });

try {
  const seed = await seeder(s.BASE);
  await seed.shareModels();
  const ann = await seed.user({ name: 'Ann Auto' });

  await s.step('sign in; Automations is in the sidebar; the empty list explains automations', async () => {
    await signIn(s, ann);
    await page.waitForSelector('[data-testid="sidebar"] a[href="/automations"]', { visible: true });
    await s.navigating(() => page.click('[data-testid="sidebar"] a[href="/automations"]'));
    await waitPath(s, /^\/automations$/);
    await page.waitForSelector('[data-testid="automations-page"] .ui-empty', { visible: true });
    const h1 = await page.$eval('h1', (e) => e.textContent);
    if (h1 !== 'Automations') throw new Error(`h1 ${h1}`);
    await shots(s, SHOTS, 'automations-empty');
    await axe(s, 'empty list');
  });

  await s.step('new automation: the editor starts with a daily schedule and previews its next runs', async () => {
    await s.navigating(() => page.click('[data-testid="automations-new"]'));
    await waitPath(s, /^\/automations\/new$/);
    await page.waitForSelector('#automation-name', { visible: true });
    const model = await page.$eval('#automation-model', (e) => e.value);
    if (model !== 'mock') throw new Error(`default model ${model}`);
    // AUTO-7: web search, image generation and the code interpreter are off on this server: no switches for them.
    if (await page.$('[data-testid="automation-features"]')) throw new Error('capabilities offered while turned off');
    const p = await preview();
    if (p.items?.length !== 5) throw new Error(`preview ${JSON.stringify(p)}`);
    if (!/Every day at 09:00/.test(await page.$eval('[data-testid="automation-schedule-summary"]', (e) => e.textContent))) throw new Error('summary');
  });

  await s.step('AUTO-3 custom rules: MINUTELY, BYSECOND and unknown parts are refused; a bad BYDAY is invalid', async () => {
    s.expectHttp(422, /^\/api\/v1\/automations\/schedule-preview$/, 'POST');
    await choose(s, '#automation-preset', 'Custom');
    await page.waitForSelector('#automation-rule', { visible: true });
    for (const [rule, re] of [
      ['FREQ=MINUTELY', /MINUTELY is not allowed/],
      ['FREQ=DAILY;BYSECOND=0', /BYSECOND/],
      ['FREQ=WEEKLY;FOO=1', /FOO is not allowed/],
      ['FREQ=WEEKLY;BYDAY=XX', /isn't a valid rule/],
    ]) {
      await retype(s, '#automation-rule', rule);
      await previewWhere((x) => re.test(x.error || ''), `preview error ${re} for ${rule}`);
    }
    // Resizing to the phone reloads the page (a new, empty form): write the rule again for each picture.
    const minutely = async () => {
      await page.waitForSelector('#automation-preset', { visible: true });
      await choose(s, '#automation-preset', 'Custom');
      await page.waitForSelector('#automation-rule', { visible: true });
      await retype(s, '#automation-rule', 'FREQ=MINUTELY');
      await previewWhere((x) => /MINUTELY/.test(x.error || ''), 'error shown');
    };
    await shots(s, SHOTS, 'automations-editor-rule-error', { prepare: minutely });
    await minutely();
  });

  await s.step('AUTO-4 the minimum interval: BYMINUTE=0,10 is too close; BYMINUTE=0,30 is accepted', async () => {
    await retype(s, '#automation-rule', 'FREQ=HOURLY;BYMINUTE=0,10');
    await previewWhere((x) => /closer together than the minimum of 15 minutes/.test(x.error || ''), 'interval_too_short');
    await retype(s, '#automation-rule', 'FREQ=HOURLY;BYMINUTE=0,30');
    const p = await previewWhere((x) => x.items?.length === 5, 'half-hourly preview');
    const minutes = p.items.map((t) => whenOf(t).slice(-2));
    if (minutes.some((m) => m !== '00' && m !== '30')) throw new Error(`minutes ${minutes}`);
    if (!/at least 15 minutes apart/.test(await page.$eval('[data-testid="automation-preview"]', (e) => e.textContent))) throw new Error('hint');
  });

  await s.step('AUTO-5 first Monday of the month at 09:00 New York; Monday 09:00 weekly keeps the wall time across the DST change', async () => {
    await choose(s, '#automation-timezone', 'America/New_York');
    await retype(s, '#automation-rule', 'FREQ=MONTHLY;BYDAY=MO;BYSETPOS=1');
    await fill(s, '#automation-start', '2026-11-02T09:00');
    // The rule is read back in words; picking "Monthly" shows it with the controls: a weekday › First › Monday.
    await waitFor(async () => /first Monday/.test(await page.$eval('[data-testid="automation-schedule-summary"]', (e) => e.textContent)), { what: 'summary' });
    await choose(s, '#automation-preset', 'Monthly');
    await page.waitForSelector('#automation-nth', { visible: true });
    const controls = await page.$$eval(['#automation-monthly-by', '#automation-nth', '#automation-nth-day'].join(','), (els) => els.map((e) => e.value));
    if (JSON.stringify(controls) !== '["Weekday","1","Mon"]') throw new Error(`controls ${controls}`);
    if (!/Every month on the first Monday at 09:00/.test(await page.$eval('[data-testid="automation-schedule-summary"]', (e) => e.textContent))) {
      throw new Error('summary');
    }
    const p = await previewWhere((x) => x.items?.length === 5, 'monthly preview');
    for (const t of p.items) {
      if (!/^Mon [A-Z][a-z]{2} [1-7], \d{4} · 09:00 E[SD]T/.test(t)) throw new Error(`not a first Monday 09:00 New York: ${t}`);
    }
    // Weekly on Mondays from now: the wall time stays 09:00 whether the zone is on EDT or EST.
    await choose(s, '#automation-preset', 'Weekly');
    await page.waitForSelector('[data-testid="automation-days"]', { visible: true });
    const pressed = await page.$$eval('[data-testid="automation-days"] [aria-pressed="true"]', (els) => els.map((e) => e.dataset.day));
    if (JSON.stringify(pressed) !== '["MO"]') throw new Error(`days ${pressed}`);
    const weekly = await previewWhere((x) => x.items?.length === 5, 'weekly preview');
    if (weekly.items.some((t) => !/^Mon .* · 09:00 E[SD]T/.test(t))) throw new Error(JSON.stringify(weekly.items));
  });

  /** Fill the editor: every weekday at 08:30 Berlin, same chat. */
  async function briefing() {
    await page.waitForSelector('#automation-name', { visible: true });
    await fill(s, '#automation-name', 'Morning briefing');
    await fill(s, '#automation-prompt', 'Summarise the news for');
    await clickText(s, '[data-testid="automation-var"]', /^\{\{CURRENT_DATE\}\}$/);
    await waitFor(async () => (await page.$eval('#automation-prompt', (e) => e.value)) === 'Summarise the news for {{CURRENT_DATE}}', { what: 'variable inserted' });
    await choose(s, '#automation-timezone', 'Europe/Berlin');
    await choose(s, '#automation-preset', 'Weekdays');
    await fill(s, '#automation-start', '2026-10-14T08:30');
    await choose(s, '#automation-target', 'same_chat');
    const summary = await page.$eval('[data-testid="automation-schedule-summary"]', (e) => e.textContent);
    if (!/Every weekday at 08:30 · Europe\/Berlin/.test(summary)) throw new Error(summary);
    return previewWhere((x) => x.items?.length === 5 && x.items.every((t) => / · 08:30 /.test(t)), 'weekday preview');
  }

  await s.step('build "every weekday at 08:30 Berlin" with the controls, write the prompt with a variable, save', async () => {
    await shots(s, SHOTS, 'automations-editor', { prepare: briefing });
    const p = await briefing();
    s.firstPreview = whenOf(p.items[0]);
    await axe(s, 'editor');
    await noSidewaysScroll(s, 'editor');
    await s.navigating(() => page.click('[data-testid="automation-save"]'));
    await waitPath(s, /^\/automations\/[0-9a-f-]{36}$/);
    await page.waitForSelector('[data-testid="automation-detail"]', { visible: true });
  });

  await s.step('AUTO-1 the saved automation: on, version 1, no runs yet, next run = the first weekday 08:30 Berlin after now', async () => {
    const [a] = await automations(seed, ann);
    if (!a || a.name !== 'Morning briefing' || !a.enabled || a.version !== 1 || a.consecutiveFailures !== 0 || a.lastRunAt !== null) {
      throw new Error(JSON.stringify(a));
    }
    if (a.owner.id !== ann.id || a.prompt !== 'Summarise the news for {{CURRENT_DATE}}' || a.target.mode !== 'same_chat') throw new Error(JSON.stringify(a));
    if (a.schedule.rrule !== 'FREQ=WEEKLY;BYDAY=MO,TU,WE,TH,FR' || a.schedule.start !== '2026-10-14T08:30' || a.timezone !== 'Europe/Berlin') {
      throw new Error(JSON.stringify(a.schedule));
    }
    const next = Date.parse(a.nextRunAt);
    const isRun = (ms) => localIn(ms, 'Europe/Berlin').endsWith('T08:30') && [1, 2, 3, 4, 5].includes(weekdayIn(ms, 'Europe/Berlin'));
    if (!(next > Date.now()) || !isRun(next)) throw new Error(`nextRunAt ${a.nextRunAt}`);
    // No earlier weekday 08:30 after now (stepping back a day at a time; DST shifts by at most an hour).
    for (let d = 1; d <= 4; d++) {
      const earlier = Date.parse(a.nextRunAt) - d * 86400000;
      for (const shift of [0, -3600000, 3600000]) if (earlier + shift > Date.now() && isRun(earlier + shift)) throw new Error(`missed ${new Date(earlier + shift).toISOString()}`);
    }
    // The page says the same, in Berlin time, and the preview's first run was this one.
    const shown = whenOf(await page.$eval('[data-testid="automation-next"]', (e) => e.textContent));
    if (shown !== s.firstPreview) throw new Error(`page ${shown} vs preview ${s.firstPreview}`);
    const sched = await page.$eval('[data-testid="automation-schedule"]', (e) => e.textContent);
    if (sched !== 'Every weekday at 08:30 · Europe/Berlin') throw new Error(sched);
    if ((await page.$eval('[data-testid="automation-state"]', (e) => e.textContent)) !== 'On') throw new Error('state');
    await page.waitForSelector('[data-testid="automation-runs-empty"]', { visible: true });
    await shots(s, SHOTS, 'automations-detail-new');
    await axe(s, 'detail');
    await noSidewaysScroll(s, 'detail');
  });

  await s.step('AUTO-12 turning it off clears the next run; turning it on computes it again', async () => {
    await clickText(s, '[data-testid="automation-detail"] [role="switch"]', /^On$/);
    await waitFor(async () => /No next run while off/.test(await page.$eval('[data-testid="automation-next"]', (e) => e.textContent)), { what: 'off' });
    let [a] = await automations(seed, ann);
    if (a.enabled || a.nextRunAt !== null) throw new Error(JSON.stringify(a));
    await clickText(s, '[data-testid="automation-detail"] [role="switch"]', /^Off$/);
    await waitFor(async () => whenOf(await page.$eval('[data-testid="automation-next"]', (e) => e.textContent)) === s.firstPreview, { what: 'on again' });
    [a] = await automations(seed, ann);
    if (!a.enabled || !a.nextRunAt) throw new Error(JSON.stringify(a));
  });

  await s.step('AUTO-13 editing to a one-time run replaces the schedule; the rule is gone; next run is that time', async () => {
    await s.navigating(() => page.click('[data-testid="automation-edit"]'));
    await waitPath(s, /\/edit$/);
    await page.waitForSelector('#automation-kind', { visible: true });
    if ((await page.$eval('#automation-preset', (e) => e.value)) !== 'Weekdays') throw new Error('stored rule not shown as Weekdays');
    await choose(s, '#automation-kind', 'Once');
    const at = localIn(Date.now() + 3 * 86400000, 'Europe/Berlin').slice(0, 10) + 'T16:00';
    await fill(s, '#automation-at', at);
    await previewWhere((x) => x.items?.length === 1 && / · 16:00 /.test(x.items[0]), 'once preview');
    await s.navigating(() => page.click('[data-testid="automation-save"]'));
    await waitPath(s, /^\/automations\/[0-9a-f-]{36}$/);
    await waitFor(async () => /^Once, /.test(await page.$eval('[data-testid="automation-schedule"]', (e) => e.textContent).catch(() => '')), { what: 'once shown' });
    const [a] = await automations(seed, ann);
    if (a.schedule.kind !== 'once' || 'rrule' in a.schedule || 'start' in a.schedule) throw new Error(JSON.stringify(a.schedule));
    if (localIn(Date.parse(a.schedule.at), 'Europe/Berlin') !== at || a.nextRunAt !== a.schedule.at || a.version !== 4) throw new Error(JSON.stringify(a));
  });

  await s.step('AUTO-13 a change saved elsewhere meanwhile: 412, the editor offers the latest version', async () => {
    s.expectHttp(412, /^\/api\/v1\/automations\/[0-9a-f-]{36}$/, 'PATCH');
    await s.navigating(() => page.click('[data-testid="automation-edit"]'));
    await page.waitForSelector('#automation-name', { visible: true });
    const [a] = await automations(seed, ann);
    await seed.call('PATCH', `/api/v1/automations/${a.id}`, { name: 'Renamed in another tab' }, ann);
    await retype(s, '#automation-name', 'My new name');
    await page.click('[data-testid="automation-save"]');
    await page.waitForSelector('[data-testid="automation-conflict"]', { visible: true });
    await page.click('[data-testid="automation-reload"]');
    await waitFor(async () => (await page.$eval('#automation-name', (e) => e.value)) === 'Renamed in another tab', { what: 'latest loaded' });
    if (await page.$('[data-testid="automation-conflict"]')) throw new Error('conflict still shown');
    await s.navigating(() => clickText(s, 'button', /^Cancel$/));
    await waitPath(s, /^\/automations\/[0-9a-f-]{36}$/);
  });

  await s.step('local checks: empty name and prompt, a weekly rule without days, an end before the start', async () => {
    await s.goto('/automations/new', { waitFor: '#automation-name' });
    await page.click('[data-testid="automation-save"]');
    await page.waitForSelector('[data-testid="automation-form-error"]', { visible: true });
    const errs = await texts(s, '.ui-field-error');
    if (!errs.includes('Give it a name.') || !errs.includes('Write the prompt to send.')) throw new Error(JSON.stringify(errs));
    await choose(s, '#automation-preset', 'Weekly');
    await page.waitForSelector('[data-testid="automation-days"]', { visible: true });
    // The day buttons work from the keyboard (focus, Space).
    for (const d of await page.$$eval('[data-testid="automation-days"] [aria-pressed="true"]', (els) => els.map((e) => e.dataset.day))) {
      await page.focus(`[data-testid="automation-days"] [data-day="${d}"]`);
      await page.keyboard.press('Space');
    }
    await waitFor(async () => (await page.$$('[data-testid="automation-days"] [aria-pressed="true"]')).length === 0, { what: 'days cleared' });
    await choose(s, '#automation-end', 'Until');
    await fill(s, '#automation-until', '2020-01-01');
    await page.click('[data-testid="automation-save"]');
    await waitFor(async () => {
      const e = await texts(s, '.ui-field-error');
      return e.includes('Pick at least one day.') && e.includes('The last day is before the first run.');
    }, { what: 'rule errors' });
    if ((await automations(seed, ann)).length !== 1) throw new Error('saved anyway');
  });

  await s.step('AUTO-9 the list: next to run first, off ones last; sort by name; search', async () => {
    await seedAutomation(seed, { name: 'beta hourly', schedule: { kind: 'rrule', rrule: 'FREQ=HOURLY', start: '2026-10-14T00:00' } }, ann);
    await seedAutomation(seed, { name: 'Alpha off', enabled: false }, ann);
    await s.goto('/automations', { waitFor: '[data-testid="automation-row"]' });
    await waitFor(async () => (await page.$$('[data-testid="automation-row"]')).length === 3, { what: '3 rows' });
    const names = () => page.$$eval('[data-testid="automation-row"]', (els) => els.map((e) => e.dataset.name));
    if (JSON.stringify(await names()) !== '["beta hourly","Renamed in another tab","Alpha off"]') throw new Error(JSON.stringify(await names()));
    await choose(s, '#automations-sort', 'Name');
    await waitFor(async () => JSON.stringify(await names()) === '["Alpha off","beta hourly","Renamed in another tab"]', { what: 'by name' });
    await page.type('#automations-search', 'hour');
    await waitFor(async () => JSON.stringify(await names()) === '["beta hourly"]', { what: 'search' });
    await retype(s, '#automations-search', '');
    await choose(s, '#automations-enabled', 'Off');
    await waitFor(async () => JSON.stringify(await names()) === '["Alpha off"]', { what: 'off only' });
    await choose(s, '#automations-enabled', 'Any');
    await waitFor(async () => (await names()).length === 3, { what: 'all again' });
    await shots(s, SHOTS, 'automations-list');
    await axe(s, 'list');
    await noSidewaysScroll(s, 'list');
  });

  await s.step('the list follows changes made elsewhere (realtime) and toggles in place', async () => {
    const [x] = (await automations(seed, ann)).filter((a) => a.name === 'Alpha off');
    await seed.call('PATCH', `/api/v1/automations/${x.id}`, { name: 'Alpha renamed' }, ann);
    await page.waitForSelector('[data-testid="automation-row"][data-name="Alpha renamed"]', { visible: true, timeout: 10000 });
    await page.click('[data-testid="automation-row"][data-name="Alpha renamed"] [role="switch"]');
    await toast(s, /Alpha renamed is on/);
    const a = (await automations(seed, ann)).find((y) => y.id === x.id);
    if (!a.enabled || !a.nextRunAt) throw new Error(JSON.stringify(a));
  });

  await s.step('delete from the list', async () => {
    await page.click('[data-testid="automation-row"][data-name="beta hourly"] [data-testid="automation-delete"]');
    await page.waitForSelector('[role="dialog"]', { visible: true });
    await clickText(s, '[role="dialog"] button', /^Delete$/);
    await waitFor(async () => !(await page.$('[data-testid="automation-row"][data-name="beta hourly"]')), { what: 'row gone' });
    if ((await automations(seed, ann)).some((a) => a.name === 'beta hourly')) throw new Error('not deleted');
  });

  await finish(s);
} catch (err) {
  await finish(s, err);
}
