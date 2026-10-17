// sidebar e2e (6): a chat's usage in the sidebar (features/context-usage.md rule 6): its cost (or tokens) on hover,
// from the list's `usageSummary`; search results sorted by cost; a chat's settings with the switch for automatic
// summaries (rule 19).
import { axe, finish, launch, seeder, signIn, sleep, waitFor } from '../lib.mjs';
import { USAGE_FAILS, cost, count, settled } from '../chat-thread/lib/usage.mjs';
import { PANEL, helpers } from './shared.js';

const s = await launch(process.argv[2], { tag: 'sidebar:usage', out: USAGE_FAILS });
const { page } = s;
const h = helpers(s);

try {
  const seed = await seeder(s.BASE);
  await seed.shareModels(['mock', 'mock-reasoner', 'mock-tools']);
  await seed.settings('tasks', { titleEnabled: false, tagsEnabled: false, followUpsEnabled: false });
  await seed.settings('telemetry', { prices: [{ model: 'mock', inputPerMillion: 2.5, outputPerMillion: 10, cachedInputPerMillion: null, perUnit: 0 }] });
  const short = await seed.chat({ title: 'Walk notes short', message: 'Which boots?' });
  const long = await seed.chat({ title: 'Walk notes long', message: 'Plan the first day.' });
  await seed.send(long.id, 'Plan the second day.');
  await seed.send(long.id, 'Plan the third day.');
  const unpriced = await seed.chat({ title: 'Walk notes estimate', model: 'mock-reasoner', message: 'How far is it?' });
  const sums = {};
  for (const c of [short, long, unpriced]) sums[c.id] = await settled(seed, c.id);

  await s.step('sign in', () => signIn(s));

  await s.step('rule 6: hovering a chat shows its cost, or its tokens when it has no price', async () => {
    await s.goto('/', { waitFor: h.rowSel(long.id) });
    await page.hover(h.rowSel(long.id));
    const shown = await waitFor(
      () => page.$eval(h.rowSel(long.id), (a) => {
        const u = a.querySelector('[data-testid="sidebar-chat-usage"]');
        return u && getComputedStyle(u).display !== 'none' ? u.textContent.trim() : null;
      }),
      { what: 'the usage on hover' },
    );
    const want = cost(sums[long.id].costMicros, sums[long.id].currency);
    if (shown !== want) throw new Error(`hover shows "${shown}", server ${want}`);
    const title = await page.$eval(h.rowSel(long.id), (a) => a.title);
    if (!title.includes(want)) throw new Error(`row title: ${title}`);
    await page.hover(h.rowSel(unpriced.id));
    const other = await page.$eval(h.rowSel(unpriced.id), (a) => a.querySelector('[data-testid="sidebar-chat-usage"]').textContent.trim());
    if (other !== `${count(sums[unpriced.id].totalTokens)} tokens`) throw new Error(`unpriced chat shows "${other}"`);
    // Not hovered: the age, not the usage.
    await page.mouse.move(900, 400);
    const hidden = await page.$eval(h.rowSel(short.id), (a) => getComputedStyle(a.querySelector('[data-testid="sidebar-chat-usage"]')).display);
    if (hidden !== 'none') throw new Error('usage shown without hover');
  });

  await s.step('search results sorted by cost (then tokens)', async () => {
    await page.click('[data-testid="sidebar-search"]');
    await page.type('[data-testid="sidebar-search"]', 'Walk notes');
    const results = () => page.$$eval(`${PANEL} [data-testid="sidebar-result"]`, (els) => els.map((e) => e.dataset.chatId));
    await waitFor(async () => (await results()).length === 3, { what: 'three results' });
    await page.click('[data-testid="sidebar-results-by-cost"]');
    const byCost = [short, long, unpriced]
      .map((c) => ({ id: c.id, u: sums[c.id] }))
      .sort((a, b) => (b.u.costMicros ?? -1) - (a.u.costMicros ?? -1) || b.u.totalTokens - a.u.totalTokens)
      .map((x) => x.id);
    await waitFor(async () => (await results()).join() === byCost.join(), { what: `results by cost ${byCost}` });
    if ((await page.$eval('[data-testid="sidebar-results-by-cost"]', (b) => b.getAttribute('aria-pressed'))) !== 'true') throw new Error('not pressed');
    await axe(s, 'sidebar-results-by-cost');
    await page.click('[data-testid="sidebar-search-clear"]');
  });

  await s.step('rule 19: a chat’s settings turn automatic summaries off and on', async () => {
    await h.openChatMenu(short.id);
    await h.choose('sidebar-action-settings');
    await page.waitForSelector('[data-testid="chat-settings-summaries"] [role="switch"]', { visible: true });
    const sw = '[data-testid="chat-settings-summaries"] [role="switch"]';
    if ((await page.$eval(sw, (b) => b.getAttribute('aria-checked'))) !== 'true') throw new Error('summaries are off on a new chat');
    await sleep(400); // the dialog fades in: measure contrast once it is opaque
    await axe(s, 'chat-settings');
    await page.$eval(sw, (b) => b.click());
    await waitFor(async () => (await seed.call('GET', `/api/v1/chats/${short.id}`)).contextSummaryEnabled === false, { what: 'off stored' });
    await waitFor(async () => (await page.$eval(sw, (b) => b.getAttribute('aria-checked'))) === 'false', { what: 'the switch off' });
    await page.$eval(sw, (b) => b.click());
    await waitFor(async () => (await seed.call('GET', `/api/v1/chats/${short.id}`)).contextSummaryEnabled === true, { what: 'on stored' });
    await page.click('[data-testid="chat-settings-done"]');
    await waitFor(async () => !(await page.$('[data-testid="chat-settings-dialog"]')), { what: 'the dialog to close' });
  });
} catch (err) {
  await finish(s, err);
}
await finish(s);
