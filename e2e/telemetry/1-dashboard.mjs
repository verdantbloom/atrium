// Admin › Usage and Settings › My usage on Atrium API v1. Replies by three people on two models make real usage
// records; the raw records and live activity show at once, the dashboards after the server's first rollup (it runs
// five minutes after start: rule 5, not configurable), so this test waits for it. Then: totals, the chart (range,
// metric, split, table view, keyboard), top lists with drill-down, the group filter, hourly granularity, the CSV
// export, a deleted user, the user's own usage, and what non-admins can't see.
//
//   node e2e/telemetry/1-dashboard.mjs http://127.0.0.1:22570
import { axe, finish, launch, noSidewaysScroll, seeder, shots, signIn, signOut, sleep, waitFor, waitPath } from '../lib.mjs';
import { SHOTS, choose, tileValue } from './helpers.js';

const s = await launch(process.argv[2], { tag: 'telemetry-dashboard', out: SHOTS });
const { page } = s;
const started = Date.now();

const fmt = (n) => n.toLocaleString('en-US');
const utcDay = (ms) => Math.floor(ms / 86400000) * 86400000;

try {
  const seed = await seeder(s.BASE);
  await seed.shareModels(['mock', 'mock-reasoner']);
  await seed.settings('telemetry', { prices: [{ model: 'mock', inputPerMillion: 2, outputPerMillion: 8 }] });
  const ann = await seed.user({ name: 'Ann Usage' });
  const bob = await seed.user({ name: 'Bob Usage' });
  const team = await seed.group({ name: 'Team A', memberIds: [ann.id] });

  const annChat = await seed.chat({ title: 'Ann one', message: 'Hello' }, ann);
  await seed.chat({ title: 'Ann two', message: 'Hello again' }, ann);
  await seed.chat({ model: 'mock-reasoner', title: 'Bob one', message: 'Think' }, bob);
  await seed.chat({ title: 'Admin one', message: 'Hi' });

  await signIn(s);

  await s.step('TEL-1, TEL-17: the records list each model call at once, newest first; a run drills in', async () => {
    // Background tasks of the replies (titles, tags, follow-ups) end a little later: wait until no more arrive.
    let count = -1;
    await waitFor(async () => {
      const n = (await seed.call('GET', '/api/v1/admin/usage/records?limit=200')).items.length;
      const still = n === count;
      count = n;
      return still;
    }, { timeout: 60000, interval: 3000, what: 'records to settle' });
    // The page must list exactly what the server has. A background task can still add a record while the page loads
    // (seen on Postgres): then the count before and after the load differ, and the page is loaded again.
    let api;
    await waitFor(
      async () => {
        const before = (await seed.call('GET', '/api/v1/admin/usage/records?limit=200')).items.length;
        await s.goto('/admin/usage/records', { waitFor: '[data-testid="record"]' });
        await s.idle();
        api = await seed.call('GET', '/api/v1/admin/usage/records?limit=200');
        if (api.items.length !== before) return false;
        const shown = await page.$$eval('[data-testid="record"]', (els) => els.length);
        if (shown !== api.items.length) throw new Error(`shown ${shown}, api ${api.items.length}`);
        return true;
      },
      { timeout: 60000, interval: 1000, what: 'records shown as stored' },
    );
    const chats = api.items.filter((r) => r.kind === 'chat');
    if (chats.length < 4) throw new Error(`chat records: ${chats.length}`);
    const times = api.items.map((r) => Date.parse(r.occurredAt));
    if (times.some((t, i) => i > 0 && t > times[i - 1])) throw new Error('not newest first');
    const r = chats.find((x) => x.chatId === annChat.id);
    if (!r || r.user?.id !== ann.id || r.modelId !== 'mock' || r.status !== 'ok' || !(r.outputTokens > 0) || r.costMicros === null) throw new Error(JSON.stringify(r));
    await s.goto(`/admin/usage/records?runId=${r.runId}`, { waitFor: '[data-testid="records-scope-chip"]' });
    // The reply's model call, plus the background tasks of the same run (title, tags, follow-ups).
    const ofRun = (await seed.call('GET', `/api/v1/admin/usage/records?runId=${r.runId}`)).items.map((x) => x.kind);
    if (ofRun.filter((k) => k === 'chat').length !== 1) throw new Error(`run records ${ofRun}`);
    await waitFor(async () => (await page.$$eval('[data-testid="record"]', (els) => els.map((e) => e.dataset.kind))).join() === ofRun.join(), { what: 'the run\'s records' });
    await shots(s, SHOTS, 'usage-records');
    await noSidewaysScroll(s, 'records');
  });

  await s.step('TEL-19: live activity shows who is online and the reply being written', async () => {
    const chat = await seed.call('POST', '/api/v1/chats', { models: ['mock'] }, bob);
    const res = await seed.call('POST', `/api/v1/chats/${chat.id}/messages`, { parentId: null, content: 'A long one please', models: ['mock'] }, bob);
    await s.goto('/admin/usage/activity', { waitFor: '[data-testid="activity-tiles"]' });
    await waitFor(async () => Number(await tileValue(s, 'tile-online')) >= 1, { what: 'online ≥ 1' });
    await waitFor(async () => {
      if (await page.$('[data-testid="activity-model"][data-model="mock"]')) return true;
      await s.goto('/admin/usage/activity', { waitFor: '[data-testid="activity-tiles"]' });
      return false;
    }, { timeout: 20000, interval: 1500, what: 'mock in replies by model' });
    await axe(s, 'activity');
    await shots(s, SHOTS, 'usage-activity');
    await seed.waitRun(res.run.id, bob);
  });

  await s.step('before the first rollup the overview says when numbers arrive', async () => {
    await s.goto('/admin/usage', { waitFor: '[data-testid="usage-fresh"]' });
    const summary = await seed.call('GET', '/api/v1/admin/usage/summary');
    if (Date.parse(summary.dataUntil) <= 0 && !/No rollup has run yet/.test(await page.$eval('[data-testid="usage-fresh"]', (e) => e.textContent))) {
      throw new Error('no freshness note');
    }
  });

  let week;
  await s.step('TEL-7: within six minutes the dashboards include the replies (waiting for the rollup)', async () => {
    const from = new Date(utcDay(Date.now()) - 6 * 86400000).toISOString();
    const to = new Date(utcDay(Date.now()) + 86400000).toISOString();
    week = `from=${encodeURIComponent(from)}&to=${encodeURIComponent(to)}`;
    await waitFor(async () => (await seed.call('GET', `/api/v1/admin/usage/summary?${week}`)).totals.requests >= 5 && (await seed.call('GET', `/api/v1/admin/usage/summary?${week}`)).totals.activeUsers === 3, {
      timeout: Math.max(60000, 7 * 60000 - (Date.now() - started)),
      interval: 5000,
      what: 'the first rollup',
    });
    await s.idle();
  });

  let totals;
  await s.step('TEL-10, TEL-11: the last 7 days: totals and a chart of 7 daily buckets that add up', async () => {
    await choose(s, 'usage-range', '7d');
    await page.click('[data-testid="usage-refresh"]');
    totals = (await seed.call('GET', `/api/v1/admin/usage/summary?${week}`)).totals;
    await waitFor(async () => (await tileValue(s, 'tile-requests')) === fmt(totals.requests), { what: 'requests tile' });
    if ((await tileValue(s, 'tile-users')) !== '3') throw new Error(`users ${await tileValue(s, 'tile-users')}`);
    if (!/^USD \d/.test(await tileValue(s, 'tile-cost'))) throw new Error(`cost ${await tileValue(s, 'tile-cost')}`);
    const granularity = await page.$eval('[data-testid="usage-fresh"]', (e) => e.dataset.granularity);
    if (granularity !== 'day') throw new Error(`granularity ${granularity}`);
    await page.click('[data-testid="usage-chart"] [data-testid="chart-table-toggle"]');
    const cells = await page.$$eval('[data-testid="chart-table"] tbody tr', (trs) => trs.map((tr) => Number(tr.querySelector('td').textContent.replace(/,/g, ''))));
    if (cells.length !== 7) throw new Error(`buckets ${cells.length}`);
    if (cells.reduce((a, b) => a + b, 0) !== totals.inputTokens + totals.outputTokens) throw new Error(`sum ${cells} vs ${totals.inputTokens + totals.outputTokens}`);
    await page.click('[data-testid="usage-chart"] [data-testid="chart-table-toggle"]');
    await page.waitForSelector('[data-testid="usage-chart"] svg');
    await axe(s, 'overview');
    await shots(s, SHOTS, 'usage-overview');
    await noSidewaysScroll(s, 'overview');
  });

  await s.step('TEL-12: split by model: a legend per series, stacked columns, a tooltip from the keyboard', async () => {
    await choose(s, 'usage-split', 'model');
    const api = await seed.call('GET', `/api/v1/admin/usage/timeseries?${week}&interval=day&metric=tokens&groupBy=model&top=5`);
    await waitFor(async () => (await page.$$('[data-testid="usage-chart"] [data-testid="legend-item"]')).length === api.series.length, { what: 'legend items' });
    const legend = await page.$$eval('[data-testid="usage-chart"] [data-testid="legend-item"]', (els) => els.map((e) => e.textContent));
    if (!legend.some((l) => l.startsWith('mock-reasoner')) || !legend.some((l) => l.startsWith('mock'))) throw new Error(legend.join(' | '));
    const sum = api.series.reduce((a, x) => a + x.total, 0);
    if (sum !== totals.inputTokens + totals.outputTokens) throw new Error('series do not add up to the total');
    await page.focus('[data-testid="usage-chart"] .telemetry-plot');
    await page.keyboard.press('End');
    await page.waitForSelector('[data-testid="chart-tooltip"]', { visible: true });
    const tip = await page.$eval('[data-testid="chart-tooltip"]', (e) => e.textContent);
    if (!/mock/.test(tip)) throw new Error(`tooltip ${tip}`);
    await shots(s, SHOTS, 'usage-split', {
      prepare: async () => {
        await page.waitForSelector('[data-testid="usage-chart"] svg');
        await page.$eval('[data-testid="usage-timeseries"]', (el) => el.scrollIntoView({ block: 'start' }));
      },
    });
  });

  await s.step('TEL-14: top users; drilling into Ann scopes every figure to her', async () => {
    await choose(s, 'usage-by', 'user');
    await choose(s, 'usage-sort', '-requests');
    const api = await seed.call('GET', `/api/v1/admin/usage/breakdown?${week}&by=user&sort=-requests&limit=10`);
    await waitFor(async () => (await page.$$('[data-testid="breakdown-row"]')).length === api.items.length + (api.other ? 1 : 0), { what: 'user rows' });
    const first = await page.$eval('[data-testid="breakdown-row"] th', (e) => e.textContent);
    if (first !== (api.items[0].label ?? 'Deleted user')) throw new Error(`first row ${first}`);
    await page.click(`[data-testid="breakdown-row"][data-key="${ann.id}"] [data-testid="breakdown-filter"]`);
    await page.waitForSelector('[data-testid="usage-user-chip"]');
    const mine = (await seed.call('GET', `/api/v1/admin/usage/summary?${week}&userId=${ann.id}`)).totals;
    await waitFor(async () => (await tileValue(s, 'tile-requests')) === fmt(mine.requests), { what: 'Ann\'s requests' });
    if ((await tileValue(s, 'tile-users')) !== '1') throw new Error('more than one user');
    await page.click('[data-testid="usage-user-chip"] button');
    await waitFor(async () => (await tileValue(s, 'tile-requests')) === fmt(totals.requests), { what: 'everyone again' });
  });

  await s.step('TEL-15: the group filter limits the figures to Team A', async () => {
    await choose(s, 'usage-group', team.id);
    const g = (await seed.call('GET', `/api/v1/admin/usage/summary?${week}&groupId=${team.id}`)).totals;
    await waitFor(async () => (await tileValue(s, 'tile-requests')) === fmt(g.requests), { what: 'team requests' });
    if ((await tileValue(s, 'tile-users')) !== '1') throw new Error('team has one active member');
    await choose(s, 'usage-group', '');
  });

  await s.step('TEL-9: the last 24 hours come from hourly rollups', async () => {
    await choose(s, 'usage-range', '24h');
    await waitFor(() => page.$eval('[data-testid="usage-fresh"]', (e) => e.dataset.granularity === 'hour').catch(() => false), { what: 'hourly' });
    await page.click('[data-testid="usage-chart"] [data-testid="chart-table-toggle"]');
    const n = await page.$$eval('[data-testid="chart-table"] tbody tr', (trs) => trs.length);
    if (n !== 24) throw new Error(`hours ${n}`);
    await page.click('[data-testid="usage-chart"] [data-testid="chart-table-toggle"]');
  });

  await s.step('a custom range is checked before asking: more than 400 days is refused', async () => {
    await choose(s, 'usage-range', 'custom');
    await page.waitForSelector('#telemetry-from');
    await page.$eval('#telemetry-from', (el) => {
      const set = Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value').set;
      set.call(el, '2024-01-01');
      el.dispatchEvent(new Event('input', { bubbles: true }));
    });
    await waitFor(() => page.$eval('[data-testid="usage-to"] .ui-field-error', (e) => /400 days/.test(e.textContent)).catch(() => false), { what: 'range error' });
    await choose(s, 'usage-range', '7d');
    await waitFor(async () => (await tileValue(s, 'tile-requests')) === fmt(totals.requests), { what: 'back to 7 days' });
  });

  await s.step('TEL-16: the CSV export has the documented columns and one row per day × user × model × connection × kind × source', async () => {
    const href = await page.$eval('[data-testid="usage-export"]', (a) => a.href);
    const res = await page.evaluate(async (u) => {
      const r = await fetch(u);
      return { type: r.headers.get('content-type'), disposition: r.headers.get('content-disposition'), body: await r.text() };
    }, href);
    if (!/text\/csv/.test(res.type) || !/attachment; filename="atrium-usage-/.test(res.disposition)) throw new Error(JSON.stringify(res).slice(0, 300));
    const [head, ...lines] = res.body.trim().split(/\r?\n/);
    const want = 'day,user_id,user_email,model_id,connection_id,kind,source,requests,errors,cancelled,input_tokens,output_tokens,reasoning_tokens,cached_input_tokens,units,cost_micros,duration_ms_total';
    if (head !== want) throw new Error(`header ${head}`);
    const keys = lines.map((l) => l.split(',').slice(0, 7).join());
    if (new Set(keys).size !== keys.length || lines.length === 0) throw new Error('rows are not unique per dimension');
    if (!lines.some((l) => l.includes(ann.email))) throw new Error('no row for Ann');
  });

  await s.step('TEL-22: a deleted user keeps their usage and shows as "Deleted user"', async () => {
    await seed.call('DELETE', `/api/v1/users/${bob.id}`);
    await page.click('[data-testid="usage-refresh"]');
    await waitFor(() => page.$$eval('[data-testid="breakdown-row"] th', (ths) => ths.some((t) => t.textContent === 'Deleted user')), { what: 'deleted user row' });
    const after = (await seed.call('GET', `/api/v1/admin/usage/summary?${week}`)).totals;
    if (after.requests < totals.requests) throw new Error('usage lost');
  });

  await signOut(s);

  await s.step('TEL-20: Ann sees only her own usage, one entry per day, without costs', async () => {
    await signIn(s, ann);
    await s.goto('/settings/usage', { waitFor: '[data-testid="my-usage-totals"]' });
    const from = new Date(utcDay(Date.now()) - 29 * 86400000).toISOString();
    const to = new Date(utcDay(Date.now()) + 86400000).toISOString();
    const mine = await seed.call('GET', `/api/v1/me/usage?from=${encodeURIComponent(from)}&to=${encodeURIComponent(to)}`, undefined, ann);
    if (mine.daily.length !== 30 || mine.totals.costMicros !== null) throw new Error(JSON.stringify(mine.totals));
    await waitFor(async () => (await tileValue(s, 'my-tile-requests')) === fmt(mine.totals.requests), { what: 'my requests' });
    if ((await tileValue(s, 'my-tile-input')) !== fmt(mine.totals.inputTokens)) throw new Error('input tokens');
    if (await page.$('[data-testid="my-tile-cost"]')) throw new Error('cost shown');
    const models = await page.$$eval('[data-testid="my-usage-model"] th', (ths) => ths.map((t) => t.textContent));
    if (JSON.stringify(models) !== JSON.stringify(mine.models.map((m) => m.modelId))) throw new Error(models.join());
    await page.click('[data-testid="my-usage-chart"] [data-testid="chart-table-toggle"]');
    if ((await page.$$eval('[data-testid="chart-table"] tbody tr', (trs) => trs.length)) !== 30) throw new Error('days');
    await page.click('[data-testid="my-usage-chart"] [data-testid="chart-table-toggle"]');
    await axe(s, 'my usage');
    await shots(s, SHOTS, 'usage-mine');
    await noSidewaysScroll(s, 'my usage');
  });

  await s.step('TEL-18: Admin › Usage is not for users', async () => {
    s.expectHttp(403, /^\/api\/v1\/admin\//);
    await s.goto('/admin/usage');
    await sleep(500);
    if (await page.$('[data-testid="usage-admin"]')) throw new Error('the dashboard rendered');
    for (const p of ['/api/v1/admin/usage/summary', '/api/v1/admin/activity', '/api/v1/admin/settings/telemetry']) {
      try {
        await seed.call('GET', p, undefined, ann);
        throw new Error(`${p} answered`);
      } catch (e) {
        if (e.status !== 403) throw e;
      }
    }
  });

  await s.step('TEL-21: with usage hidden from users the tab goes away (403 feature_disabled)', async () => {
    await seed.settings('telemetry', { showUsageToUsers: false });
    await s.goto('/settings/notifications', { waitFor: '[data-testid="frame-tab-notifications"]' });
    await page.waitForSelector('[data-testid="pref-share"]');
    if (await page.$('[data-testid="frame-tab-usage"]')) throw new Error('My usage still listed');
    try {
      await seed.call('GET', '/api/v1/me/usage', undefined, ann);
      throw new Error('answered');
    } catch (e) {
      if (e.status !== 403 || e.code !== 'feature_disabled' || e.problem?.feature !== 'my_usage') throw e;
    }
    await waitPath(s, /^\/settings\/notifications$/);
  });
} catch (err) {
  await finish(s, err);
}
await finish(s);
