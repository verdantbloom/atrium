// telemetry e2e (2): conversation reports (features/context-usage.md rules 8, 11, 12). Admin › Usage › Conversations
// lists the most expensive conversations first, filters by person, group and model, and opens one through the audited
// admin read (CTX-6, CTX-9); Settings › My usage › Conversations lists only the caller's (CTX-10).
import { axe, finish, launch, noSidewaysScroll, seeder, signIn, signOut, sleep, waitFor, waitPath } from '../lib.mjs';
import { USAGE_FAILS, cost, exact, panelRows, settled } from '../chat-thread/lib/usage.mjs';
import { choose } from './helpers.js';

const s = await launch(process.argv[2], { tag: 'telemetry:conversations', out: USAGE_FAILS });
const { page } = s;

const rows = () =>
  page.$$eval('[data-testid="conv-report-row"]', (els) =>
    els.map((e) => ({
      id: e.dataset.chatId,
      title: e.querySelector('th').textContent.trim(),
      tokens: e.querySelector('[data-testid="conv-report-tokens"]')?.textContent.trim(),
      cost: e.querySelector('[data-testid="conv-report-cost"]')?.textContent.trim() ?? null,
    })),
  );

async function waitRows(ids, what) {
  try {
    return await waitFor(async () => {
      const r = await rows();
      return r.length === ids.length && r.every((x, i) => x.id === ids[i]) ? r : null;
    }, { what });
  } catch (e) {
    throw new Error(`${e.message}: on screen ${JSON.stringify(await rows())}, wanted ${JSON.stringify(ids)}`);
  }
}

try {
  const seed = await seeder(s.BASE);
  await seed.shareModels(['mock', 'mock-reasoner', 'mock-tools']);
  await seed.settings('tasks', { titleEnabled: false, tagsEnabled: false, followUpsEnabled: false });
  await seed.settings('telemetry', {
    prices: [
      { model: 'mock', inputPerMillion: 2.5, outputPerMillion: 10, cachedInputPerMillion: null, perUnit: 0 },
      { model: 'mock-reasoner', inputPerMillion: 30, outputPerMillion: 120, cachedInputPerMillion: null, perUnit: 0 },
    ],
  });
  const ann = await seed.user({ name: 'Ann Report' });
  const bob = await seed.user({ name: 'Bob Report' });
  const team = await seed.group({ name: 'Trail team', memberIds: [ann.id] });
  // Bob's conversation on the dearer model costs more than Ann's two-question one on the cheap model.
  const annChat = await seed.chat({ title: 'Packing list', message: 'What should I pack for two days?' }, ann);
  await seed.send(annChat.id, 'And for rain?', {}, ann);
  const bobChat = await seed.chat({ title: 'Ferry times', model: 'mock-reasoner', message: 'When does the first ferry leave?' }, bob);
  const own = await seed.chat({ title: 'My own notes', message: 'Remind me of the hut code.' });
  for (const [c, as] of [[annChat, ann], [bobChat, bob], [own, undefined]]) await settled(seed, c.id, as);
  const report = await seed.call('GET', '/api/v1/admin/telemetry/chats?sort=-cost');
  const order = report.items.map((r) => r.chatId);

  await s.step('sign in', () => signIn(s));

  await s.step('CTX-9: the conversations tab lists the dearest first, with owners, tokens and costs', async () => {
    if (order[0] !== bobChat.id) throw new Error(`the server's order: ${JSON.stringify(report.items.map((r) => r.title))}`);
    await s.goto('/admin/usage/chats', { waitFor: '[data-testid="conv-report"]' });
    const r = await waitRows(order, 'the report rows');
    const top = report.items[0];
    if (r[0].title !== 'Ferry times' || r[0].tokens !== exact(top.totals.inputTokens + top.totals.outputTokens) || r[0].cost !== cost(top.totals.costMicros, report.currency)) {
      throw new Error(`first row ${JSON.stringify(r[0])} vs ${JSON.stringify(top.totals)}`);
    }
    await axe(s, 'admin-conversations');
    await noSidewaysScroll(s, 'admin-conversations', [320, 390, 768, 1440]);
  });

  await s.step('sort by tokens', async () => {
    await choose(s, 'conv-sort', '-tokens');
    const byTokens = (await seed.call('GET', '/api/v1/admin/telemetry/chats?sort=-tokens')).items.map((r) => r.chatId);
    await waitRows(byTokens, 'rows by tokens');
    await choose(s, 'conv-sort', '-cost');
    await waitRows(order, 'rows by cost again');
  });

  await s.step('filters: a person (from the owner), a group, a model', async () => {
    const owner = await page.$$('[data-testid="conv-report-owner"]');
    let annOwner = null;
    for (const b of owner) if ((await b.evaluate((e) => e.textContent.trim())) === 'Ann Report') annOwner = b;
    await annOwner.click();
    await page.waitForSelector('[data-testid="usage-user-chip"]', { visible: true });
    await waitRows([annChat.id], 'only Ann');
    await page.click('[data-testid="usage-user-chip"] button');
    await waitRows(order, 'everyone again');
    await choose(s, 'usage-group', team.id);
    await waitRows([annChat.id], 'the group');
    await choose(s, 'usage-group', '');
    await choose(s, 'usage-model', 'mock-reasoner');
    await waitRows([bobChat.id], 'the model');
    await choose(s, 'usage-model', '');
    await waitRows(order, 'no filter');
    // There is no kind or source filter here (a conversation sums every kind).
    if (await page.$('[data-testid="usage-kind"]')) throw new Error('kind filter on the conversations report');
  });

  await s.step('CTX-6: a row opens the conversation’s usage through the audited admin read', async () => {
    const since = new Date(Date.now() - 1000).toISOString();
    const btns = await page.$$('[data-testid="conv-report-open"]');
    await btns[0].click();
    await page.waitForSelector('[data-testid="admin-chat-usage"] [data-testid="chat-usage"]', { visible: true });
    const usage = await seed.call('GET', `/api/v1/users/${bob.id}/chats/${bobChat.id}/usage`);
    const tokens = await page.$eval('[data-testid="conv-tile-tokens"] .telemetry-tile-value', (e) => e.textContent.trim());
    if (tokens !== exact(usage.totals.inputTokens + usage.totals.outputTokens)) throw new Error(`tokens ${tokens}`);
    const models = await panelRows(page, 'conv-by-model');
    if (models[0].name !== 'mock-reasoner') throw new Error(`models ${JSON.stringify(models)}`);
    const audit = await waitFor(
      async () => (await seed.call('GET', `/api/v1/admin/audit-log?action=chats.admin_usage_read&targetId=${bobChat.id}&from=${encodeURIComponent(since)}`)).items,
      { what: 'the audit entry' },
    );
    if (!audit.length) throw new Error('no audit entry');
    await page.click('[data-testid="admin-chat-read"]');
    await page.waitForSelector('[data-testid="admin-chat-thread"]', { visible: true });
    const text = await page.$eval('[data-testid="admin-chat-thread"]', (e) => e.innerText);
    if (!text.includes('When does the first ferry leave?')) throw new Error(`thread: ${text.slice(0, 200)}`);
    await sleep(400); // the sheet fades in: measure contrast once it is opaque
    await axe(s, 'admin-chat-usage');
    await page.keyboard.press('Escape');
  });

  await s.step('CTX-10: My usage lists only my conversations, and opens them', async () => {
    await signOut(s);
    await signIn(s, ann);
    await s.goto('/settings/usage', { waitFor: '[data-testid="my-usage"]' });
    const mine = (await seed.call('GET', '/api/v1/me/usage/chats?sort=-tokens', undefined, ann)).items.map((r) => r.chatId);
    if (mine.join() !== annChat.id) throw new Error(`the server's own report: ${mine}`);
    await page.waitForSelector('[data-testid="my-conversations"]', { visible: true });
    await waitRows([annChat.id], 'my conversations');
    const r = (await rows())[0];
    if (r.title !== 'Packing list' || r.cost !== null) throw new Error(`my row ${JSON.stringify(r)} (costs are off for users)`);
    await axe(s, 'my-conversations');
    await noSidewaysScroll(s, 'my-conversations', [320, 390, 1440]);
    await page.click('[data-testid="conv-report-open"]');
    await waitPath(s, new RegExp(`^/c/${annChat.id}$`));
  });
} catch (err) {
  await finish(s, err);
}
await finish(s);
