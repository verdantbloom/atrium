// Helpers for the calendar e2e suites.
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { sleep, waitFor } from '../../lib.mjs';

/** The zone the browser runs in for every calendar test (so local times are known). */
export const ZONE = 'Europe/Berlin';

/**
 * Open `/calendar` on a view and date and wait for its window to load. When the calendar is already open this is an
 * in-app navigation (History API + popstate, as the app's own links do), so the shell isn't loaded again.
 */
export async function openCalendar(s, view, date, page = s.page) {
  const url = `/calendar?view=${view}&date=${date}`;
  const here = await page.$('[data-testid="calendar-page"]');
  if (here) {
    await page.evaluate((u) => {
      history.pushState(null, '', u);
      dispatchEvent(new PopStateEvent('popstate'));
    }, url);
    await page.waitForSelector(`[data-testid="calendar-view"][data-view="${view}"]`);
    await sleep(120);
    await waitLoaded(page);
  } else if (page === s.page) {
    await s.goto(url, { waitFor: '[data-testid="calendar-page"]' });
    await waitLoaded(page);
  } else {
    await page.goto(s.BASE + url, { waitUntil: 'domcontentloaded' });
    await page.waitForSelector('[data-testid="calendar-page"]', { visible: true });
    await waitLoaded(page);
  }
}

/** Wait until the view has loaded its window (no fetch in flight, at least one load done). */
export async function waitLoaded(page, { after = null, timeout = 15000 } = {}) {
  await waitFor(
    () =>
      page.$eval('[data-testid="calendar-view"]', (el, a) => Number(el.dataset.loads) > (a ?? 0) && !document.querySelector('.calendar-loading'), after).catch(() => false),
    { timeout, what: 'calendar window loaded' },
  );
}

/** The number of window loads so far (pass to waitLoaded({ after }) to wait for the next one). */
export const loads = (page) => page.$eval('[data-testid="calendar-view"]', (el) => Number(el.dataset.loads));

/** Event buttons in the view: `{ event, occurrence, title, label }` (label: the button's text, screen-reader parts included). */
export const shownEvents = (page) =>
  page.$$eval('[data-testid="calendar-view"] [data-testid="calendar-event"]', (els) =>
    els.map((e) => ({ event: e.dataset.event, occurrence: e.dataset.occurrence, title: e.dataset.title, label: e.textContent.replace(/\s+/g, ' ').trim() })),
  );

/** Wait until an event whose accessible name contains `text` is (or, with `gone`, is no longer) in the view. */
export async function waitEvent(page, text, { gone = false, timeout = 15000 } = {}) {
  return waitFor(
    async () => {
      const found = (await shownEvents(page)).filter((e) => e.title.includes(text));
      return gone ? found.length === 0 : found.length ? found : null;
    },
    { timeout, what: `${gone ? 'no ' : ''}event "${text}" in the view` },
  );
}

/** Set an input's value the way a user's edit would (React sees input and change events). */
export async function setValue(page, sel, value) {
  await page.$eval(
    sel,
    (el, v) => {
      const setter = Object.getOwnPropertyDescriptor(Object.getPrototypeOf(el), 'value').set;
      setter.call(el, v);
      el.dispatchEvent(new Event('input', { bubbles: true }));
      el.dispatchEvent(new Event('change', { bubbles: true }));
    },
    value,
  );
}

/** Replace a text field's content by typing. */
export async function typeInto(page, sel, value) {
  await page.focus(sel);
  await page.keyboard.down('Control');
  await page.keyboard.press('KeyA');
  await page.keyboard.up('Control');
  await page.keyboard.press('Backspace');
  if (value) await page.type(sel, value);
}

/**
 * Fill the open event form. Fields: title, calendar (id), allDay, start/end (date), startTime/endTime, zone, repeat
 * (NONE, DAILY, WEEKLY, MONTHLY, YEARLY, CUSTOM), weekdays (['MO', ...] toggled), monthly (DAY_OF_MONTH, WEEKDAY_OF_MONTH),
 * interval, ends (NEVER, UNTIL, COUNT), until, count, rule, reminders ([minutes]), location, description.
 */
export async function fillEvent(page, f) {
  const P = '[data-testid="calendar-editor"]';
  await page.waitForSelector(`${P} #calendar-ev-title`, { visible: true });
  if (f.title !== undefined) await typeInto(page, '#calendar-ev-title', f.title);
  if (f.calendar) await page.select('#calendar-ev-calendar', f.calendar);
  if (f.allDay !== undefined) {
    const on = await page.$eval(`${P} [role="switch"]`, (el) => el.getAttribute('aria-checked') === 'true');
    if (on !== f.allDay) await page.click(`${P} [role="switch"]`);
  }
  if (f.start) await setValue(page, '#calendar-ev-start-date', f.start);
  if (f.startTime) await setValue(page, '#calendar-ev-start-time', f.startTime);
  if (f.end) await setValue(page, '#calendar-ev-end-date', f.end);
  if (f.endTime) await setValue(page, '#calendar-ev-end-time', f.endTime);
  if (f.zone) await page.select('#calendar-ev-zone', f.zone);
  if (f.repeat) await page.select('#calendar-ev-repeat', f.repeat);
  if (f.interval) await setValue(page, '#calendar-ev-interval', String(f.interval));
  for (const d of f.weekdays || []) await page.click(`[data-testid="calendar-weekday-${d}"]`);
  if (f.monthly) await page.select('#calendar-ev-monthly', f.monthly);
  if (f.ends) await page.select('#calendar-ev-ends', f.ends);
  if (f.until) await setValue(page, '#calendar-ev-until', f.until);
  if (f.count) await setValue(page, '#calendar-ev-count', String(f.count));
  if (f.rule !== undefined) await typeInto(page, '#calendar-ev-rule', f.rule);
  for (const m of f.reminders || []) await page.select('#calendar-ev-reminder', String(m));
  if (f.location !== undefined) await typeInto(page, '#calendar-ev-location', f.location);
  if (f.description !== undefined) await typeInto(page, '#calendar-ev-description', f.description);
}

/** Close the toasts in the corner (they can sit over a dialog's buttons). */
export async function clearToasts(page) {
  await page.$$eval('.ui-toast button', (bs) => bs.forEach((b) => b.click()));
  await waitFor(async () => !(await page.$('.ui-toast')), { what: 'toasts closed' });
}

/** Click a dialog button by test id (after closing toasts that may cover it). */
export async function press(page, testId) {
  await clearToasts(page);
  await page.click(`[data-testid="${testId}"]`);
}

/** Press the event form's Save (after closing toasts that may cover it). */
export async function clickSave(page) {
  await clearToasts(page);
  await page.click('[data-testid="calendar-editor-save"]');
}

/** Save the form; with `scope` (this, following, all) answer the scope question. Waits for the form to close. */
export async function saveEvent(page, scope) {
  await clickSave(page);
  if (scope) {
    await page.waitForSelector(`[data-testid="calendar-scope-${scope}"]`, { visible: true });
    await page.click(`[data-testid="calendar-scope-${scope}"]`);
    await press(page, 'calendar-scope-confirm');
  }
  await waitFor(async () => !(await page.$('[data-testid="calendar-editor"]')) && !(await page.$('[data-testid="calendar-scope"]')), {
    what: 'event form closed',
  });
}

/** Open the details of the first shown event whose name contains `text` (or with `occurrence`). */
export async function openEvent(page, text, occurrence) {
  const sel = occurrence ? `[data-testid="calendar-view"] [data-testid="calendar-event"][data-occurrence="${occurrence}"]` : null;
  if (sel) await page.click(sel);
  else {
    const handle = await waitFor(
      () => page.evaluateHandle((t) => [...document.querySelectorAll('[data-testid="calendar-view"] [data-testid="calendar-event"]')].find((e) => e.dataset.title.includes(t)) || null, text).then((h) => h.asElement()),
      { what: `event ${text}` },
    );
    await handle.click();
  }
  await page.waitForSelector('[data-testid="calendar-details-when"]', { visible: true });
}

/** Close the open dialog with Escape and wait for it to go. */
export async function closeDialog(page, testId) {
  await page.keyboard.press('Escape');
  await waitFor(async () => !(await page.$(`[data-testid="${testId}"]`)), { what: `${testId} closed` });
}

/** Choose an item of a calendar's menu in the list. */
export async function calendarMenu(page, calendarId, item) {
  const row = `.calendar-side [data-calendar="${calendarId}"]`;
  await page.click(`${row} [data-testid="calendar-cal-menu"]`);
  await page.waitForSelector(`[data-testid="${item}"]`, { visible: true });
  await page.click(`[data-testid="${item}"]`);
}

/** The items of a calendar's menu (test ids), closing it again. */
export async function calendarMenuItems(page, calendarId) {
  const row = `.calendar-side [data-calendar="${calendarId}"]`;
  await page.click(`${row} [data-testid="calendar-cal-menu"]`);
  await page.waitForSelector('[role="menu"]', { visible: true });
  const ids = await page.$$eval('[role="menu"] [data-testid]', (els) => els.map((e) => e.dataset.testid));
  await page.keyboard.press('Escape');
  await sleep(150);
  return ids;
}

/** Occurrences of the window from the API (as `as`). */
export async function occurrences(seed, from, to, as, calendarIds = []) {
  const q = calendarIds.map((id) => `&calendarId=${id}`).join('');
  return (await seed.call('GET', `/api/v1/calendar/events?from=${from}&to=${to}${q}`, undefined, as)).items;
}

/** Downloads of `page` go to a fresh directory. */
export async function downloadsTo(page) {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'atrium-calendar-dl-'));
  const cdp = await page.createCDPSession();
  await cdp.send('Browser.setDownloadBehavior', { behavior: 'allow', downloadPath: dir });
  return dir;
}

/** Wait for a finished download in `dir`; returns `{ name, text }`. */
export async function downloaded(dir, timeout = 15000) {
  const name = await waitFor(() => fs.readdirSync(dir).find((f) => !f.endsWith('.crdownload')), { timeout, what: 'download' });
  await sleep(200);
  return { name, text: fs.readFileSync(path.join(dir, name), 'utf8') };
}

/** Write `text` to a temp file named `name`; returns its path (for file inputs). */
export function tempFile(name, text) {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'atrium-calendar-file-'));
  const p = path.join(dir, name);
  fs.writeFileSync(p, text);
  return p;
}

/** A VCALENDAR with the given VEVENT/VTODO blocks (CRLF lines). */
export const ics = (...blocks) => ['BEGIN:VCALENDAR', 'VERSION:2.0', 'PRODID:-//Atrium e2e//EN', ...blocks.flat(), 'END:VCALENDAR', ''].join('\r\n');

export const vevent = (fields) => ['BEGIN:VEVENT', ...fields, 'END:VEVENT'];
