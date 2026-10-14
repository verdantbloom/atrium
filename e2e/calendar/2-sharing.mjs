// Calendar e2e, several people: sharing a calendar with a group from the share dialog, what readers and writers can
// do (and are not offered), changes arriving live on `calendar:<id>`, moving an event between calendars, an admin
// without a grant, a revoked grant ending the topic, the subscription link's permission and feature, and the
// calendar feature and permission gates. Steps name the acceptance criteria of spec/features/calendar.md.
//
//   node e2e/calendar/2-sharing.mjs http://127.0.0.1:22550
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { axe, finish, launch, seeder, shots, signIn, signOut, sleep, waitFor } from '../lib.mjs';
import {
  ZONE,
  calendarMenu,
  calendarMenuItems,
  closeDialog,
  fillEvent,
  openCalendar,
  openEvent,
  press,
  saveEvent,
  shownEvents,
  waitEvent,
  waitLoaded,
} from './support/helpers.mjs';

const HERE = path.dirname(fileURLToPath(import.meta.url));
const SHOTS = process.env.ATRIUM_SHOTS || path.resolve(HERE, '../../reports/ar-calendar');
const base = process.argv[2];

const s = await launch(base, { tag: 'calendar-sharing', out: SHOTS });
const { page } = s;
await page.emulateTimezone(ZONE);

let seed;
let ann;
let bob;
let ops;
let oncall;
let annPersonal;
let shiftA;

/** The row of a calendar in the list, and its second line (`Admin · view only`). */
const rowText = (id) => page.$eval(`.calendar-side [data-calendar="${id}"]`, (e) => e.textContent).catch(() => null);
const sharedIds = () =>
  page.$$eval('.calendar-side .calendar-list-section', (secs) => {
    const shared = secs.find((x) => x.querySelector('h2')?.textContent === 'Shared with me');
    return shared ? [...shared.querySelectorAll('[data-calendar]')].map((e) => e.dataset.calendar) : [];
  });

try {
  await s.step('setup: Ann and Bob, a group Ops with Ann, and the admin\'s On-call calendar with a shift', async () => {
    seed = await seeder(base);
    ann = await seed.user({ name: 'Ann Lee' });
    bob = await seed.user({ name: 'Bob Stone' });
    ops = await seed.group({ name: 'Ops', memberIds: [ann.id] });
    oncall = await seed.call('POST', '/api/v1/calendars', { name: 'On-call', color: '#f97316', timezone: ZONE });
    shiftA = await seed.call('POST', `/api/v1/calendars/${oncall.id}/events`, { title: 'Shift A', start: '2026-10-20T08:00:00+02:00', end: '2026-10-20T16:00:00+02:00' });
  });

  await s.step('CAL-5: the owner shares On-call with the group Ops (can view) from the share dialog', async () => {
    await signIn(s);
    await openCalendar(s, 'week', '2026-10-19');
    await calendarMenu(page, oncall.id, 'calendar-menu-share');
    await page.waitForSelector('#calendar-share-search', { visible: true });
    await page.type('#calendar-share-search', 'Ops');
    await page.waitForSelector('[data-testid="calendar-share-result"]', { visible: true });
    const results = await page.$$eval('[data-testid="calendar-share-result"]', (els) => els.map((e) => e.textContent));
    if (!results.some((r) => r.startsWith('Ops'))) throw new Error(`results: ${results}`);
    await page.$$eval('[data-testid="calendar-share-result"]', (els) => els.find((e) => e.textContent.startsWith('Ops')).click());
    await page.waitForSelector('[data-testid="calendar-share-row"]', { visible: true });
    await axe(s, 'share');
    await shots(s, SHOTS, 'share', { sizes: [['1440', { width: 1440, height: 900 }]] });
    await press(page, 'calendar-share-save');
    await waitFor(async () => !(await page.$('[data-testid="calendar-share"]')), { what: 'share dialog closed' });
    const cal = await seed.call('GET', `/api/v1/calendars/${oncall.id}`);
    const g = cal.access.grants;
    if (g.length !== 1 || g[0].principalType !== 'group' || g[0].principalId !== ops.id || g[0].level !== 'read' || cal.access.everyone !== 'none') {
      throw new Error(`access: ${JSON.stringify(cal.access)}`);
    }
    await waitFor(async () => (await rowText(oncall.id))?.includes('Shared'), { what: 'row says shared' });
    await signOut(s);
  });

  await s.step('CAL-5: Ann (in Ops) finds it under "Shared with me", view only: no edit, no form choice, 403 from the API', async () => {
    await signIn(s, ann);
    await openCalendar(s, 'week', '2026-10-19');
    annPersonal = (await seed.call('GET', '/api/v1/calendars', undefined, ann)).items.find((c) => c.isDefault);
    await waitFor(async () => (await sharedIds()).includes(oncall.id), { what: 'On-call shared with Ann' });
    const row = await rowText(oncall.id);
    if (!row.includes('Admin · view only')) throw new Error(`row: ${row}`);
    await waitEvent(page, 'Shift A');
    await openEvent(page, 'Shift A');
    if ((await page.$('[data-testid="calendar-details-edit"]')) || (await page.$('[data-testid="calendar-details-delete"]'))) throw new Error('a reader can edit');
    await closeDialog(page, 'calendar-details');
    await page.click('[data-testid="calendar-new-event"]');
    await page.waitForSelector('#calendar-ev-calendar', { visible: true });
    const choices = await page.$$eval('#calendar-ev-calendar option', (els) => els.map((e) => e.value));
    if (choices.includes(oncall.id) || !choices.includes(annPersonal.id)) throw new Error(`form calendars: ${choices}`);
    await closeDialog(page, 'calendar-editor');
    const items = await calendarMenuItems(page, oncall.id);
    if (items.sort().join() !== ['calendar-menu-export', 'calendar-menu-only'].sort().join()) throw new Error(`reader menu: ${items}`);
    let refused = null;
    await seed.call('POST', `/api/v1/calendars/${oncall.id}/events`, { title: 'x', start: '2026-10-21T08:00:00Z', end: '2026-10-21T09:00:00Z' }, ann).catch((e) => (refused = e));
    if (refused?.status !== 403) throw new Error(`reader create: ${refused?.status}`);
  });

  await s.step('CAL-31 CAL-5: "can edit" arrives live; Ann adds, changes and deletes a shift; owner-only actions stay out', async () => {
    const since = Date.now();
    await seed.call('PATCH', `/api/v1/calendars/${oncall.id}`, { access: { everyone: 'none', grants: [{ principalType: 'group', principalId: ops.id, level: 'write' }] } });
    await s.frame((f) => f.at >= since && f.topic === `calendar:${oncall.id}` && f.event === 'calendar.changed', { what: 'calendar.changed' });
    await waitFor(async () => (await rowText(oncall.id))?.includes('Admin · can edit'), { what: 'row says can edit' });
    await page.click('[data-testid="calendar-new-event"]');
    await fillEvent(page, { title: 'Shift B', calendar: oncall.id, start: '2026-10-21', startTime: '08:00', end: '2026-10-21', endTime: '16:00' });
    await saveEvent(page);
    await waitEvent(page, 'Shift B');
    const b = (await seed.call('GET', `/api/v1/calendars/${oncall.id}/events?q=Shift`)).items.find((e) => e.title === 'Shift B');
    if (b?.createdBy?.id !== ann.id || b.start !== '2026-10-21T06:00:00.000Z') throw new Error(`shift B: ${JSON.stringify(b)}`);
    await openEvent(page, 'Shift B');
    await press(page, 'calendar-details-edit');
    await fillEvent(page, { title: 'Shift B (late)', startTime: '12:00', endTime: '20:00' });
    await saveEvent(page);
    await waitEvent(page, 'Shift B (late)');
    await openEvent(page, 'Shift B (late)');
    await press(page, 'calendar-details-delete');
    await press(page, 'confirm-dialog-confirm');
    await waitEvent(page, 'Shift B', { gone: true });
    const items = await calendarMenuItems(page, oncall.id);
    for (const owner of ['calendar-menu-share', 'calendar-menu-feed', 'calendar-menu-delete']) if (items.includes(owner)) throw new Error(`writer menu has ${owner}`);
    if (!items.includes('calendar-menu-import') || !items.includes('calendar-menu-edit')) throw new Error(`writer menu: ${items}`);
    for (const [method, body] of [
      ['PATCH', { access: { everyone: 'read', grants: [] } }],
      ['DELETE', undefined],
    ]) {
      let refused = null;
      await seed.call(method, `/api/v1/calendars/${oncall.id}`, body, ann).catch((e) => (refused = e));
      if (refused?.status !== 403) throw new Error(`writer ${method}: ${refused?.status}`);
    }
    // An event added elsewhere appears here without a reload (CAL-31).
    const at = Date.now();
    await seed.call('POST', `/api/v1/calendars/${oncall.id}/events`, { title: 'Shift C', start: '2026-10-22T08:00:00+02:00', end: '2026-10-22T16:00:00+02:00' });
    await s.frame((f) => f.at >= at && f.topic === `calendar:${oncall.id}` && f.event === 'calendar.event_changed' && f.data.change === 'created', { what: 'event_changed created' });
    await waitEvent(page, 'Shift C');
    await shots(s, SHOTS, 'shared-week', { prepare: () => waitLoaded(page) });
    await axe(s, 'shared-week');
  });

  await s.step('CAL-30: moving an event to a calendar Ann can write; both topics hear it; a read-only target is refused', async () => {
    const swap = await seed.call('POST', `/api/v1/calendars/${annPersonal.id}/events`, { title: 'Swap', start: '2026-10-23T09:00:00+02:00', end: '2026-10-23T10:00:00+02:00' }, ann);
    await waitEvent(page, 'Swap');
    await openEvent(page, 'Swap');
    await press(page, 'calendar-details-edit');
    await fillEvent(page, { calendar: oncall.id });
    const since = Date.now();
    await saveEvent(page);
    const moved = await waitFor(async () => (await seed.call('GET', `/api/v1/calendars/${oncall.id}/events?q=Swap`)).items[0], { interval: 400, what: 'moved event' });
    if (moved.id !== swap.id) throw new Error(`moved: ${JSON.stringify(moved)}`);
    for (const id of [annPersonal.id, oncall.id]) {
      await s.frame((f) => f.at >= since && f.topic === `calendar:${id}` && f.event === 'calendar.event_changed', { what: `event_changed on ${id}` });
    }
    const chip = await waitFor(async () => (await shownEvents(page)).find((e) => e.title === 'Swap'), { what: 'Swap still shown' });
    if (chip.event !== swap.id) throw new Error('moved event lost');
    const ro = await seed.call('POST', '/api/v1/calendars', { name: 'Read-only', access: { everyone: 'none', grants: [{ principalType: 'group', principalId: ops.id, level: 'read' }] } });
    let refused = null;
    await seed.call('PATCH', `/api/v1/calendars/${oncall.id}/events/${swap.id}`, { calendarId: ro.id }, ann).catch((e) => (refused = e));
    if (refused?.status !== 403) throw new Error(`move to read-only: ${refused?.status}`);
  });

  await s.step('CAL-6 CAL-14: the admin gets 404 on Ann\'s private calendar; an unreadable calendarId is ignored', async () => {
    let hidden = null;
    await seed.call('GET', `/api/v1/calendars/${annPersonal.id}`).catch((e) => (hidden = e));
    if (hidden?.status !== 404) throw new Error(`admin on Ann's calendar: ${hidden?.status}`);
    const none = await seed.call('GET', `/api/v1/calendar/events?from=2026-10-01T00:00:00Z&to=2026-11-01T00:00:00Z&calendarId=${annPersonal.id}`);
    if (none.items.length !== 0) throw new Error(`admin sees ${none.items.length} of Ann's events`);
    const bobs = await seed.call('GET', `/api/v1/calendar/events?from=2026-10-01T00:00:00Z&to=2026-11-01T00:00:00Z&calendarId=${oncall.id}`, undefined, bob);
    if (bobs.items.length !== 0) throw new Error('Bob sees On-call');
  });

  await s.step('CAL-31: another user\'s socket is refused the topic', async () => {
    const token = await seed.tokenOf(bob);
    const ws = new WebSocket(`${base.replace(/^http/, 'ws')}/api/v1/realtime`, 'atrium.v1');
    const got = [];
    ws.onmessage = (m) => got.push(JSON.parse(m.data));
    await new Promise((resolve, reject) => {
      ws.onopen = resolve;
      ws.onerror = () => reject(new Error('socket failed'));
    });
    ws.send(JSON.stringify({ type: 'auth', token }));
    await waitFor(() => got.find((f) => f.type === 'ready'), { what: 'ready' });
    ws.send(JSON.stringify({ type: 'subscribe', topic: `calendar:${oncall.id}`, ref: 'c1' }));
    const answer = await waitFor(() => got.find((f) => f.ref === 'c1'), { what: 'subscribe answer' });
    ws.close();
    if (answer.type !== 'error' || !['forbidden', 'not_found'].includes(answer.code)) throw new Error(`subscribe as Bob: ${JSON.stringify(answer)}`);
  });

  await s.step('CAL-39: removing the grant ends Ann\'s topic (access_revoked) and On-call leaves her list', async () => {
    await openCalendar(s, 'week', '2026-10-19');
    const since = Date.now();
    await seed.call('PATCH', `/api/v1/calendars/${oncall.id}`, { access: { everyone: 'none', grants: [] } });
    const ended = await s.frame((f) => f.at >= since && f.type === 'unsubscribed' && f.topic === `calendar:${oncall.id}`, { timeout: 70_000, what: 'unsubscribed' });
    if (ended.reason !== 'access_revoked') throw new Error(`reason: ${ended.reason}`);
    await waitFor(async () => !(await sharedIds()).includes(oncall.id), { what: 'On-call gone' });
    await waitEvent(page, 'Shift A', { gone: true });
  });

  await s.step('CAL-29 CAL-36: the subscription link needs sharing.calendars_public; losing it stops the feed, getting it back restarts it', async () => {
    await calendarMenu(page, annPersonal.id, 'calendar-menu-feed');
    await page.waitForSelector('[data-testid="calendar-feed"]', { visible: true });
    const disabled = await page.$eval('[data-testid="calendar-feed-create"]', (b) => b.disabled);
    if (!disabled) throw new Error('create offered without sharing.calendars_public');
    await shots(s, SHOTS, 'feed-not-allowed', { sizes: [['1440', { width: 1440, height: 900 }]] });
    await closeDialog(page, 'calendar-feed');
    let refused = null;
    await seed.call('POST', `/api/v1/calendars/${annPersonal.id}/feed-token`, undefined, ann).catch((e) => (refused = e));
    if (refused?.status !== 403 || refused.code !== 'permission_denied') throw new Error(`feed without key: ${refused?.status} ${refused?.code}`);
    // The group grants the key: the dialog lets Ann make a link.
    await seed.call('PATCH', `/api/v1/groups/${ops.id}`, { permissions: { 'sharing.calendars_public': true } });
    await waitFor(async () => (await seed.call('GET', '/api/v1/me', undefined, ann)).permissions['sharing.calendars_public'] === true, { interval: 400, what: 'key granted' });
    await s.navigating(() => page.reload({ waitUntil: 'domcontentloaded' }));
    await waitLoaded(page);
    await calendarMenu(page, annPersonal.id, 'calendar-menu-feed');
    await press(page, 'calendar-feed-create');
    const url = await page.waitForSelector('#calendar-feed-url', { visible: true }).then((h) => h.evaluate((e) => e.value));
    if ((await fetch(url)).status !== 200) throw new Error('feed with the key');
    await closeDialog(page, 'calendar-feed');
    await seed.call('PATCH', `/api/v1/groups/${ops.id}`, { permissions: { 'sharing.calendars_public': false } });
    await waitFor(async () => (await fetch(url)).status === 404, { interval: 500, what: 'feed 404 without the key' });
    await seed.call('PATCH', `/api/v1/groups/${ops.id}`, { permissions: { 'sharing.calendars_public': true } });
    await waitFor(async () => (await fetch(url)).status === 200, { interval: 500, what: 'same feed back with the key' });
    // calendar.feedsEnabled off: the link stops, creating is refused, the menu no longer offers it.
    await seed.settings('calendar', { feedsEnabled: false });
    await waitFor(async () => (await fetch(url)).status === 404, { interval: 500, what: 'feed 404 with feeds off' });
    refused = null;
    await seed.call('POST', `/api/v1/calendars/${annPersonal.id}/feed-token`, undefined, ann).catch((e) => (refused = e));
    if (refused?.status !== 403 || refused.code !== 'feature_disabled' || refused.problem?.feature !== 'calendar_feeds') throw new Error(`feeds off: ${refused?.status} ${refused?.code}`);
    await s.navigating(() => page.reload({ waitUntil: 'domcontentloaded' }));
    await waitLoaded(page);
    const items = await calendarMenuItems(page, annPersonal.id);
    if (items.includes('calendar-menu-feed')) throw new Error('feed offered with feeds off');
    await seed.settings('calendar', { feedsEnabled: true });
  });

  await s.step('CAL-2: without features.calendar the page says so; with the feature off it is not there; the API agrees', async () => {
    // Leave the calendar first: its topics end when the gates close.
    await s.goto('/', { waitFor: '[data-testid="sidebar"]' });
    await seed.call('PATCH', '/api/v1/permissions/defaults', { permissions: { 'features.calendar': false } });
    await waitFor(async () => (await seed.call('GET', '/api/v1/me', undefined, ann)).permissions['features.calendar'] === false, { interval: 400, what: 'key removed' });
    let refused = null;
    await seed.call('GET', '/api/v1/calendars', undefined, ann).catch((e) => (refused = e));
    if (refused?.status !== 403 || refused.code !== 'permission_denied') throw new Error(`without key: ${refused?.status} ${refused?.code}`);
    await s.goto('/calendar', { waitFor: '[data-testid="calendar-unavailable"]' });
    if (await page.$('[data-testid="sidebar"] a[href="/calendar"]')) throw new Error('sidebar entry without the key');
    await axe(s, 'unavailable');
    await shots(s, SHOTS, 'unavailable', { sizes: [['1440', { width: 1440, height: 900 }]] });
    await seed.call('PATCH', '/api/v1/permissions/defaults', { permissions: { 'features.calendar': true } });
    await s.goto('/', { waitFor: '[data-testid="sidebar"]' });
    await seed.settings('general', { calendarEnabled: false });
    refused = null;
    await seed.call('GET', '/api/v1/calendars', undefined, ann).catch((e) => (refused = e));
    if (refused?.status !== 403 || refused.code !== 'feature_disabled') throw new Error(`feature off: ${refused?.status} ${refused?.code}`);
    await s.goto('/calendar', { waitFor: 'h1' });
    const h1 = await page.$eval('h1', (e) => e.textContent);
    if (h1 !== 'Page not found') throw new Error(`feature off page: ${h1}`);
    if (await page.$('[data-testid="sidebar"] a[href="/calendar"]')) throw new Error('sidebar entry with the feature off');
    await seed.settings('general', { calendarEnabled: true });
    await sleep(300);
  });
} catch (e) {
  await finish(s, e);
}
await finish(s);
