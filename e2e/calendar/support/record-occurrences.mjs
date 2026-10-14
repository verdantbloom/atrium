// Records how atrium-server expands recurrence rules, for the unit test that checks Atrium's own expansion
// (src/jsTest/kotlin/atrium/features/calendar/RecurrenceAgainstServerTest.kt) against it.
//
//   scripts/backend.sh 22550 start
//   node e2e/calendar/support/record-occurrences.mjs http://127.0.0.1:22550
//
// For each case it creates the series through the API, reads its occurrences with `GET /calendar/events` in windows of
// at most 366 days up to `until`, and writes src/jsTest/kotlin/atrium/features/calendar/RecordedOccurrences.kt.
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { seeder } from '../../lib.mjs';

const HERE = path.dirname(fileURLToPath(import.meta.url));
const OUT = path.resolve(HERE, '../../../src/jsTest/kotlin/atrium/features/calendar/RecordedOccurrences.kt');
const base = process.argv[2];
if (!base) throw new Error('usage: node record-occurrences.mjs <base-url>');

// name, start (local wall time or date), zone, allDay, rule, until (exclusive window end, UTC)
const CASES = [
  ['weekly Berlin across the October change (CAL-12)', '2026-10-05T09:00', 'Europe/Berlin', false, 'FREQ=WEEKLY;COUNT=10', '2027-01-01T00:00:00Z'],
  ['Monday and Wednesday for four weeks (CAL-11)', '2026-10-19T10:00', 'UTC', false, 'FREQ=WEEKLY;BYDAY=MO,WE', '2026-11-16T00:00:00Z'],
  ['monthly on the 31st skips short months', '2026-01-31T08:00', 'UTC', false, 'FREQ=MONTHLY;BYMONTHDAY=31;COUNT=8', '2027-06-01T00:00:00Z'],
  ['monthly on the 31st without BYMONTHDAY', '2026-01-31T08:00', 'Europe/Paris', false, 'FREQ=MONTHLY;COUNT=7', '2027-06-01T00:00:00Z'],
  ['last Friday of the month, New York', '2026-01-30T17:30', 'America/New_York', false, 'FREQ=MONTHLY;BYDAY=-1FR', '2027-01-01T00:00:00Z'],
  ['second Tuesday every other month', '2026-01-13T12:00', 'Asia/Tokyo', false, 'FREQ=MONTHLY;INTERVAL=2;BYDAY=2TU;COUNT=6', '2027-06-01T00:00:00Z'],
  ['every three days until a UTC instant', '2026-03-01T06:15', 'Asia/Kolkata', false, 'FREQ=DAILY;INTERVAL=3;UNTIL=20260331T004500Z', '2026-05-01T00:00:00Z'],
  ['daily on Mondays and Tuesdays only', '2026-06-01T09:00', 'UTC', false, 'FREQ=DAILY;BYDAY=MO,TU;COUNT=9', '2026-09-01T00:00:00Z'],
  ['every other week, weeks from Sunday', '2026-05-05T09:00', 'UTC', false, 'FREQ=WEEKLY;INTERVAL=2;BYDAY=TU,SU;WKST=SU;COUNT=8', '2026-12-01T00:00:00Z'],
  ['every other week, weeks from Monday', '2026-05-05T09:00', 'UTC', false, 'FREQ=WEEKLY;INTERVAL=2;BYDAY=TU,SU;WKST=MO;COUNT=8', '2026-12-01T00:00:00Z'],
  ['01:30 London on the last Sundays of October and March (overlap, gap)', '2025-10-26T01:30', 'Europe/London', false, 'FREQ=YEARLY;BYMONTH=3,10;BYDAY=-1SU;COUNT=6', '2029-06-01T00:00:00Z'],
  ['daily 02:30 Berlin through both changes (gap and overlap)', '2026-03-27T02:30', 'Europe/Berlin', false, 'FREQ=DAILY;COUNT=5', '2026-04-10T00:00:00Z'],
  ['daily 02:30 Berlin through the October overlap', '2026-10-23T02:30', 'Europe/Berlin', false, 'FREQ=DAILY;COUNT=5', '2026-11-10T00:00:00Z'],
  ['weekends, all day, until a date', '2026-11-07', 'UTC', true, 'FREQ=WEEKLY;BYDAY=SA,SU;UNTIL=20261206', '2027-01-01T00:00:00Z'],
  ['leap day yearly, all day', '2024-02-29', 'UTC', true, 'FREQ=YEARLY;COUNT=3', '2036-03-02T00:00:00Z'],
  ['yearly on the 1st and 15th of every month', '2026-01-01T07:00', 'UTC', false, 'FREQ=YEARLY;BYMONTHDAY=1,15;COUNT=30', '2027-06-01T00:00:00Z'],
  ['the 20th Monday of the year', '2026-05-18T09:00', 'UTC', false, 'FREQ=YEARLY;BYDAY=20MO;COUNT=4', '2030-06-01T00:00:00Z'],
  ['Friday the 13th', '2026-02-13T20:00', 'Europe/Berlin', false, 'FREQ=MONTHLY;BYMONTHDAY=13;BYDAY=FR;COUNT=4', '2028-12-01T00:00:00Z'],
  ['a start that does not match the rule counts', '2026-10-19T09:00', 'UTC', false, 'FREQ=WEEKLY;BYDAY=TU;COUNT=3', '2026-12-01T00:00:00Z'],
  ['daily in February only', '2026-02-26T09:00', 'UTC', false, 'FREQ=DAILY;BYMONTH=2;COUNT=6', '2027-03-01T00:00:00Z'],
  ['yearly in March with the start day, all day', '2026-01-10', 'Europe/Berlin', true, 'FREQ=YEARLY;BYMONTH=3,6;COUNT=4', '2028-07-01T00:00:00Z'],
  ['last day of each month, all day', '2026-01-31', 'UTC', true, 'FREQ=MONTHLY;BYMONTHDAY=-1;COUNT=5', '2026-07-01T00:00:00Z'],
];

const seed = await seeder(base);
const cal = await seed.call('POST', '/api/v1/calendars', { name: `Recording ${Date.now()}`, timezone: 'UTC' });

/** The instant of a wall time in a zone, through Intl (the recorder only needs it for the create request). */
function zonedIso(local, zone) {
  const [d, t] = local.split('T');
  const [y, mo, da] = d.split('-').map(Number);
  const [h, mi] = t.split(':').map(Number);
  const asUtc = Date.UTC(y, mo - 1, da, h, mi);
  const offsetAt = (ms) => {
    const parts = Object.fromEntries(
      new Intl.DateTimeFormat('en-US', { timeZone: zone, hourCycle: 'h23', year: 'numeric', month: 'numeric', day: 'numeric', hour: 'numeric', minute: 'numeric', second: 'numeric' })
        .formatToParts(new Date(ms))
        .map((p) => [p.type, p.value]),
    );
    return Date.UTC(+parts.year, +parts.month - 1, +parts.day, +parts.hour % 24, +parts.minute, +parts.second) - ms;
  };
  const guess = asUtc - offsetAt(asUtc);
  return new Date(asUtc - offsetAt(guess)).toISOString();
}

const results = [];
for (const [name, start, zone, allDay, rule, until] of CASES) {
  const body = allDay
    ? { title: name, allDay: true, startDate: start, timezone: zone, recurrence: rule }
    : { title: name, start: zonedIso(start, zone), end: new Date(Date.parse(zonedIso(start, zone)) + 30 * 60000).toISOString(), timezone: zone, recurrence: rule };
  const ev = await seed.call('POST', `/api/v1/calendars/${cal.id}/events`, body);
  const firstMs = (allDay ? Date.parse(`${start}T00:00:00Z`) : Date.parse(ev.start)) - 2 * 86400000;
  const keys = [];
  for (let from = firstMs; from < Date.parse(until); from += 360 * 86400000) {
    const to = Math.min(from + 360 * 86400000, Date.parse(until));
    const q = `/api/v1/calendar/events?from=${new Date(from).toISOString()}&to=${new Date(to).toISOString()}&calendarId=${cal.id}`;
    const page = await seed.call('GET', q);
    if (page.truncated) throw new Error(`${name}: truncated`);
    for (const o of page.items) if (o.eventId === ev.id && !keys.includes(o.occurrenceStart)) keys.push(o.occurrenceStart);
  }
  const startText = allDay ? start : ev.start;
  results.push({ name, start: startText, zone, allDay, rule, until, keys });
  console.error(`${name}: ${keys.length} occurrences`);
}

const kt = (s) => JSON.stringify(s).replace(/\$/g, '\\$');
const lines = [
  '// GENERATED by e2e/calendar/support/record-occurrences.mjs from atrium-server. Do not edit by hand.',
  'package atrium.features.calendar',
  '',
  '/** A series created on atrium-server and the occurrence keys `GET /calendar/events` returned for it before [until]. */',
  'data class RecordedSeries(',
  '    val name: String,',
  '    /** The series start as the server stored it (an instant), or `YYYY-MM-DD` for all-day series. */',
  '    val start: String,',
  '    val zone: String,',
  '    val allDay: Boolean,',
  '    val rule: String,',
  '    val until: String,',
  '    val keys: List<String>,',
  ')',
  '',
  'val RECORDED_SERIES =',
  '    listOf(',
  ...results.map(
    (r) =>
      `        RecordedSeries(\n            ${kt(r.name)},\n            ${kt(r.start)},\n            ${kt(r.zone)},\n            ${r.allDay},\n            ${kt(r.rule)},\n            ${kt(r.until)},\n            listOf(\n${r.keys.map((k) => `                ${kt(k)},`).join('\n')}\n            ),\n        ),`,
  ),
  '    )',
  '',
];
fs.mkdirSync(path.dirname(OUT), { recursive: true });
fs.writeFileSync(OUT, lines.join('\n'));
await seed.call('DELETE', `/api/v1/calendars/${cal.id}`);
console.error(`wrote ${OUT}`);
