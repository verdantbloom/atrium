// Journey 4, planning: Cleo plans her week in Atrium.
//
//  1. In the calendar she adds an event a few minutes from now, with a reminder at its start (the event form).
//  2. She writes an automation in the editor ("Tide report", daily, notify on success) and runs it now: the run shows
//     live, writes a chat, and its notification arrives under the bell.
//  3. The reminder arrives at the start (the server's 30-second tick): its notification opens the event on its day.
// Screens: the event form, the calendar with the event, the automation's runs, the notifications.
import { axe, finish, launch, noSidewaysScroll, seeder, shots, signIn, waitFor, waitPath } from '../lib.mjs';
import { clickSave, fillEvent, openCalendar, waitEvent } from '../calendar/support/helpers.mjs';
import { runRowStatuses } from '../automations/helpers.js';
import { badge, openPanel, rows } from '../notifications/helpers.js';
import { SHOTS, type } from './lib/journey.js';

const base = process.argv[2];
const s = await launch(base, { tag: 'journey:planning', out: SHOTS });
const { page } = s;

/** `ms` as the browser's local date and time (the form's fields): ["2026-10-14", "17:05"]. */
const local = (ms) => page.evaluate((t) => {
  const d = new Date(t);
  const p = (n) => String(n).padStart(2, '0');
  return [`${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())}`, `${p(d.getHours())}:${p(d.getMinutes())}`];
}, ms);

try {
  const seed = await seeder(base);
  await seed.shareModels(['mock']);
  const CLEO = await seed.user({ name: 'Cleo Planner' });
  let startMs;

  await s.step('Cleo adds an event a few minutes from now, with a reminder', async () => {
    await signIn(s, CLEO);
    // One to two minutes ahead, on a whole minute (time to fill the form); the reminder is at the start.
    startMs = Math.ceil((Date.now() + 70_000) / 60_000) * 60_000;
    const [day, time] = await local(startMs);
    const [, endTime] = await local(startMs + 30 * 60_000);
    await openCalendar(s, 'week', day);
    await page.click('[data-testid="calendar-new-event"]');
    await page.waitForSelector('[data-testid="calendar-editor"]', { visible: true });
    await fillEvent(page, { title: 'Harbour walk', start: day, startTime: time, end: day, endTime, reminders: [0], location: 'The quay' });
    await waitFor(() => page.$$eval('[data-testid="calendar-reminder"]', (els) => els.length === 1), { what: 'the reminder chip' });
    await page.screenshot({ path: `${SHOTS}/planning-event-form-1440.png` });
    await axe(s, 'event form');
    await clickSave(page);
    await waitFor(async () => !(await page.$('[data-testid="calendar-editor"]')), { what: 'form closed' });
    await waitEvent(page, 'Harbour walk');
    const from = new Date(startMs - 3600_000).toISOString();
    const to = new Date(startMs + 3600_000).toISOString();
    const occ = (await seed.call('GET', `/api/v1/calendar/events?from=${encodeURIComponent(from)}&to=${encodeURIComponent(to)}`, undefined, CLEO)).items;
    const ev = occ.find((o) => o.title === 'Harbour walk');
    if (!ev || Date.parse(ev.start) !== startMs || JSON.stringify(ev.reminders) !== '[0]') throw new Error(`stored: ${JSON.stringify(ev)}`);
    await shots(s, SHOTS, 'planning-calendar', { prepare: () => page.waitForSelector('[data-testid="calendar-view"]', { visible: true }) });
    await noSidewaysScroll(s, 'calendar');
  });

  let automationId;
  await s.step('she writes an automation and runs it now: the run shows live and writes a chat', async () => {
    await s.goto('/automations', { waitFor: '[data-testid="automations-new"]' });
    await s.navigating(() => page.click('[data-testid="automations-new"]'));
    await page.waitForSelector('#automation-name', { visible: true });
    await type(page, 'automation-name', 'Tide report');
    await type(page, 'automation-prompt', 'Write a two-line tide report for the harbour.');
    await page.select('#automation-preset', 'Daily');
    await page.evaluate(() => {
      const b = [...document.querySelectorAll('button[role="switch"]')].find((x) => /Notify me when a run succeeds/.test(x.textContent));
      if (b.getAttribute('aria-checked') !== 'true') b.click();
    });
    await s.navigating(() => page.click('[data-testid="automation-save"]'));
    await waitPath(s, /^\/automations\/[0-9a-f-]{36}$/);
    automationId = new URL(page.url()).pathname.split('/')[2];
    await page.waitForSelector('[data-testid="automation-run-now"]', { visible: true });
    await page.click('[data-testid="automation-run-now"]');
    await waitFor(async () => ['queued', 'running', 'succeeded'].includes((await runRowStatuses(s))[0]), { what: 'the run appears' });
    await waitFor(async () => (await runRowStatuses(s))[0] === 'succeeded', { what: 'the run succeeded', timeout: 60000 });
    await shots(s, SHOTS, 'planning-automation', { prepare: () => page.waitForSelector('[data-testid="automation-run-row"]', { visible: true }) });
    await axe(s, 'automation');
  });

  await s.step('the run\'s notification is under the bell and opens its chat', async () => {
    await waitFor(async () => Number(await badge(s)) >= 1, { what: 'the bell lights up' });
    await openPanel(s);
    const r = await rows(s);
    if (!r.some((x) => x.kind === 'automation_completed' && /Tide report/.test(x.text))) throw new Error(`rows ${JSON.stringify(r)}`);
    const run = (await seed.call('GET', `/api/v1/automations/${automationId}/runs`, undefined, CLEO)).items[0];
    await s.navigating(async () => {
      await page.click('[data-testid="notification"][data-kind="automation_completed"] [data-testid="notification-open"]');
      await waitPath(s, new RegExp(`^/c/${run.chatId}$`));
    });
    await page.waitForSelector('[data-testid="message-assistant"]', { visible: true });
  });

  await s.step('the reminder arrives at the start and opens the event on its day', async () => {
    const note = await waitFor(
      async () => (await seed.call('GET', '/api/v1/notifications?kind=calendar_reminder', undefined, CLEO)).items[0],
      { timeout: 300_000, interval: 2000, what: 'the reminder notification' },
    );
    if (!note.title.startsWith('Harbour walk') || note.body !== 'The quay') throw new Error(`notification ${JSON.stringify(note)}`);
    await openPanel(s);
    await waitFor(async () => (await rows(s)).some((x) => x.kind === 'calendar_reminder'), { what: 'the reminder in the panel' });
    await shots(s, SHOTS, 'planning-notifications', {
      prepare: async () => {
        await page.waitForSelector('[data-testid="notifications-bell"]', { visible: true });
        if (!(await page.$('[data-testid="notifications-panel"]'))) await openPanel(s);
      },
    });
    if (!(await page.$('[data-testid="notifications-panel"]'))) await openPanel(s);
    await s.navigating(async () => {
      await page.click('[data-testid="notification"][data-kind="calendar_reminder"] [data-testid="notification-open"]');
      await page.waitForSelector('[data-testid="calendar-details-when"]', { visible: true });
    });
    const when = await page.$eval('[data-testid="calendar-details-when"]', (e) => e.textContent);
    const [, time] = await local(startMs);
    if (!when.includes(time)) throw new Error(`details: ${when} (want ${time})`);
  });

  await finish(s);
} catch (err) {
  await finish(s, err);
}
