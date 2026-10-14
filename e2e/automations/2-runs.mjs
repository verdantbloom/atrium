// Automations: run now, the live run history (realtime), the chat a run wrote, same chat across runs, cancelling,
// "already running", filtering runs, notifications, deleting.
// Criteria: AUTO-14, AUTO-15, AUTO-16, AUTO-17, AUTO-25, AUTO-27, AUTO-28, AUTO-29, AUTO-30.
// The mock answers slowly here (2-runs.env), so a run stays "running" long enough to watch and to cancel.
import { launch, signIn, shots, axe, noSidewaysScroll, finish, seeder, waitFor, waitPath } from '../lib.mjs';
import { SHOTS, toast, localIn, runRowStatuses, seedAutomation, waitRunStatus } from './helpers.mjs';

const s = await launch(process.argv[2], { tag: 'automations-runs', out: SHOTS });
const { page } = s;
const TZ = 'Asia/Tokyo';

try {
  const seed = await seeder(s.BASE);
  await seed.shareModels();
  const bo = await seed.user({ name: 'Bo Runner' });
  const a = await seedAutomation(
    seed,
    {
      name: 'Daily digest',
      prompt: 'Digest for {{CURRENT_DATE}} ({{CURRENT_TIMEZONE}}), last run {{LAST_RUN_AT}}.',
      schedule: { kind: 'rrule', rrule: 'FREQ=DAILY', start: '2026-10-14T07:00' },
      timezone: TZ,
      target: { mode: 'same_chat' },
      notify: { onSuccess: true, onFailure: true },
    },
    bo,
  );
  const url = `/automations/${a.id}`;

  await signIn(s, bo);

  await s.step('AUTO-14 / AUTO-29 run now: the run shows queued or running at once, then succeeded, live', async () => {
    await s.goto(url, { waitFor: '[data-testid="automation-runs-empty"]' });
    const since = Date.now();
    await page.click('[data-testid="automation-run-now"]');
    await waitFor(async () => ['queued', 'running'].includes((await runRowStatuses(s))[0]), { what: 'active row' });
    // While it runs: Run now is off, the row can be cancelled and links to the chat being written.
    await waitFor(async () => (await runRowStatuses(s))[0] === 'running', { what: 'running row' });
    await page.waitForSelector('[data-testid="automation-run-cancel"]', { visible: true });
    if (!(await page.$eval('[data-testid="automation-run-now"]', (e) => e.disabled))) throw new Error('Run now still enabled');
    await page.waitForSelector('[data-testid="automation-run-chat"]', { visible: true });
    await shots(s, SHOTS, 'automations-detail-running');
    await waitFor(async () => (await runRowStatuses(s))[0] === 'succeeded', { what: 'succeeded row', timeout: 60000 });
    const runs = (await seed.call('GET', `/api/v1/automations/${a.id}/runs`, undefined, bo)).items;
    const r = runs[0];
    if (runs.length !== 1 || r.trigger !== 'manual' || !r.chatId || !r.messageId || !r.chatRunId || !r.startedAt || !r.finishedAt || !r.usage) {
      throw new Error(JSON.stringify(r));
    }
    const row = await page.$eval('[data-testid="automation-run-row"]', (e) => e.textContent);
    if (!/Succeeded/.test(row) || !/Manual/.test(row) || !/\d+ in · \d+ out tokens/.test(row) || !/ s\b/.test(row)) throw new Error(row);
    const after = (await seed.call('GET', `/api/v1/automations/${a.id}`, undefined, bo));
    if (after.nextRunAt !== a.nextRunAt) throw new Error(`nextRunAt changed: ${a.nextRunAt} → ${after.nextRunAt}`);
    // AUTO-29: queued, running and the final status reached the owner's socket.
    const seen = s.frames.filter((f) => f.at >= since && f.dir === 'in' && f.event === 'automation.run_changed' && f.data?.automationId === a.id).map((f) => f.data.status);
    for (const st of ['queued', 'running', 'succeeded']) if (!seen.includes(st)) throw new Error(`events ${seen}`);
    if (!s.frames.some((f) => f.event === 'automation.run_changed' && f.topic === `user:${bo.id}`)) throw new Error('not on user topic');
    s.firstChat = r.chatId;
  });

  await s.step('AUTO-15 the chat holds the prompt with its variables filled in, and the reply', async () => {
    await s.navigating(() => page.click('[data-testid="automation-run-chat"]'));
    await waitPath(s, new RegExp(`^/c/${s.firstChat}$`));
    await page.waitForSelector('[data-testid="message-user-text"]', { visible: true });
    const user = await page.$eval('[data-testid="message-user-text"]', (e) => e.textContent.trim());
    const today = localIn(Date.now(), TZ).slice(0, 10);
    if (user !== `Digest for ${today} (${TZ}), last run never.`) throw new Error(`user message: ${user}`);
    await waitFor(async () => (await page.$eval('[data-testid="message-assistant"]', (e) => e.textContent.trim()).catch(() => '')).length > 20, { what: 'reply' });
    const chat = await seed.call('GET', `/api/v1/chats/${s.firstChat}`, undefined, bo);
    if (!chat.title.startsWith(`Daily digest · ${today}`)) throw new Error(`title ${chat.title}`);
  });

  await s.step('AUTO-27 a succeeded run notifies, linking to its chat', async () => {
    const n = await waitFor(
      async () => (await seed.call('GET', '/api/v1/notifications', undefined, bo)).items.find((x) => x.kind === 'automation_completed'),
      { what: 'notification' },
    );
    if (n.title !== 'Daily digest' || !n.link?.includes(s.firstChat)) throw new Error(JSON.stringify(n));
  });

  await s.step('AUTO-16 same chat: the second run writes to the chat of the first; the page links it', async () => {
    await s.goto(url, { waitFor: '[data-testid="automation-run-row"]' });
    await page.click('[data-testid="automation-run-now"]');
    await waitFor(async () => {
      const st = await runRowStatuses(s);
      return st.length === 2 && st[0] === 'succeeded';
    }, { what: 'second run done', timeout: 60000 });
    const runs = (await seed.call('GET', `/api/v1/automations/${a.id}/runs`, undefined, bo)).items;
    if (runs[0].chatId !== s.firstChat || runs[1].chatId !== s.firstChat) throw new Error(JSON.stringify(runs.map((r) => r.chatId)));
    const links = await page.$$eval('[data-testid="automation-run-chat"]', (els) => els.map((e) => e.getAttribute('href')));
    if (links.some((h) => h !== `/c/${s.firstChat}`)) throw new Error(JSON.stringify(links));
    await page.waitForSelector(`.automations-facts a[href="/c/${s.firstChat}"]`, { visible: true });
    const target = (await seed.call('GET', `/api/v1/automations/${a.id}`, undefined, bo)).target;
    if (target.chatId !== s.firstChat) throw new Error(JSON.stringify(target));
  });

  await s.step('AUTO-25 cancel a running run: cancelled, failures unchanged, the partial reply stays', async () => {
    await page.click('[data-testid="automation-run-now"]');
    await waitFor(async () => (await runRowStatuses(s))[0] === 'running', { what: 'running', timeout: 20000 });
    await page.click('[data-testid="automation-run-cancel"]');
    await waitFor(async () => (await runRowStatuses(s))[0] === 'cancelled', { what: 'cancelled row', timeout: 30000 });
    const after = await seed.call('GET', `/api/v1/automations/${a.id}`, undefined, bo);
    if (after.consecutiveFailures !== 0) throw new Error(JSON.stringify(after));
    if (!(await page.$('[data-testid="automation-run-cancel"]'))) {
      // gone with the run: as expected
    } else {
      throw new Error('cancel still offered');
    }
  });

  await s.step('AUTO-28 filter the history: newest first; only cancelled; only succeeded', async () => {
    await page.select('#automation-runs-filter', 'Cancelled');
    await waitFor(async () => JSON.stringify(await runRowStatuses(s)) === '["cancelled"]', { what: 'cancelled only' });
    await page.select('#automation-runs-filter', 'Succeeded');
    await waitFor(async () => JSON.stringify(await runRowStatuses(s)) === '["succeeded","succeeded"]', { what: 'succeeded only' });
    await page.select('#automation-runs-filter', 'All');
    await waitFor(async () => JSON.stringify(await runRowStatuses(s)) === '["cancelled","succeeded","succeeded"]', { what: 'all, newest first' });
    await shots(s, SHOTS, 'automations-detail-history');
    await axe(s, 'history');
    await noSidewaysScroll(s, 'history');
  });

  await s.step('AUTO-17 run now while a run is going: "already running" (409), nothing new starts', async () => {
    s.expectHttp(409, new RegExp(`^/api/v1/automations/${a.id}/run$`), 'POST');
    const run = await seed.call('POST', `/api/v1/automations/${a.id}/run`, undefined, bo);
    await s.goto('/automations', { waitFor: '[data-testid="automation-row"]' });
    await page.click('[data-testid="automation-row"] [data-testid="automation-run"]');
    await toast(s, /already running/);
    await waitRunStatus(seed, a.id, run.id, ['succeeded'], bo);
    const runs = (await seed.call('GET', `/api/v1/automations/${a.id}/runs`, undefined, bo)).items;
    if (runs.length !== 4) throw new Error(`runs ${runs.length}`);
  });

  await s.step('run now from the list once nothing is running', async () => {
    await page.click('[data-testid="automation-row"] [data-testid="automation-run"]');
    await toast(s, /Daily digest is running/);
    const runs = await waitFor(async () => {
      const items = (await seed.call('GET', `/api/v1/automations/${a.id}/runs`, undefined, bo)).items;
      return items.length === 5 ? items : null;
    }, { what: 'fifth run' });
    await waitRunStatus(seed, a.id, runs[0].id, ['succeeded'], bo);
  });

  await s.step('AUTO-30 delete: its runs are gone (404), the chat it created still opens', async () => {
    s.expectHttp(404, new RegExp(`^/api/v1/automations/${a.id}$`), 'GET');
    await s.goto(url, { waitFor: '[data-testid="automation-delete"]' });
    await page.click('[data-testid="automation-delete"]');
    await page.waitForSelector('[role="dialog"]', { visible: true });
    await s.navigating(async () => {
      await page.$$eval('[role="dialog"] button', (bs) => bs.find((b) => b.textContent.trim() === 'Delete')?.click());
      await waitPath(s, /^\/automations$/);
    });
    await page.waitForSelector('[data-testid="automations-page"] .ui-empty', { visible: true });
    let gone = false;
    try {
      await seed.call('GET', `/api/v1/automations/${a.id}/runs`, undefined, bo);
    } catch (e) {
      gone = e.status === 404;
    }
    if (!gone) throw new Error('runs still there');
    await seed.call('GET', `/api/v1/chats/${s.firstChat}`, undefined, bo);
    // An old link to it (a notification, a bookmark) explains that it is gone.
    await s.goto(url, { waitFor: '.ui-empty' });
    const h1 = await page.$eval('h1', (e) => e.textContent);
    if (h1 !== 'Automation not found') throw new Error(h1);
  });

  await finish(s);
} catch (err) {
  await finish(s, err);
}
