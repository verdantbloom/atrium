// chat-thread e2e (6): a conversation's usage and cost (features/context-usage.md). The top bar's chip and its panel
// show the server's numbers (CTX-3, CTX-7) and follow `chat.usage.updated` (CTX-8); costs appear once a price is set
// (CTX-4), are "~" while some calls had none, and stay hidden from people while `showCostToUsers` is off (CTX-5); a
// reply's footer details show its tokens and cost (rule 9); the panel's replies open the message in the thread.
import { axe, finish, launch, noSidewaysScroll, seeder, signIn, signOut, sleep, waitFor, waitPath } from '../lib.mjs';
import { chatIdOf, sel, send, waitReplies } from './lib/thread.mjs';
import { USAGE_FAILS, chip, chipMatches, chipSel, chipText, cost, exact, panelRows } from './lib/usage.mjs';

const s = await launch(process.argv[2], { tag: 'chat-thread:usage', out: USAGE_FAILS });
const { page } = s;
const PRICE = { model: 'mock', inputPerMillion: 2.5, outputPerMillion: 10, cachedInputPerMillion: null, perUnit: 0 };

async function openPanel() {
  await page.click(chipSel);
  await page.waitForSelector('[data-testid="chat-usage"]', { visible: true });
  await s.idle(300);
}

async function closePanel() {
  await page.keyboard.press('Escape');
  await waitFor(async () => !(await page.$('[data-testid="chat-usage-panel"]')), { what: 'the panel to close' });
}

const tile = (id) => page.$eval(`[data-testid="${id}"] .telemetry-tile-value`, (e) => e.textContent.trim()).catch(() => null);

try {
  const seed = await seeder(s.BASE);
  await seed.shareModels(['mock', 'mock-reasoner', 'mock-tools']);
  const ann = await seed.user({ name: 'Ann Usage' });

  await s.step('sign in', () => signIn(s));

  let chatId;
  await s.step('CTX-7: after a reply the chip shows the chat’s running totals (tokens; no cost without prices)', async () => {
    await s.goto('/', { waitFor: sel.input });
    if (await page.$(chipSel)) throw new Error('a new chat shows a usage chip');
    await send(s, 'How should I plan a two day walk along the coast?');
    await waitReplies(s, 1);
    chatId = chatIdOf(page);
    const u = await chipMatches(s, seed, chatId);
    if (u.costMicros !== null || !/^[\d.]+k? tokens$/.test(chipText(u))) throw new Error(`unpriced chip: ${chipText(u)}`);
    // The totals equal the sum of the chat's records (CTX-7).
    const records = (await seed.call('GET', `/api/v1/admin/usage/records?chatId=${chatId}&limit=200`)).items;
    const sum = records.reduce((a, r) => a + r.inputTokens + r.outputTokens, 0);
    if (sum !== u.totalTokens) throw new Error(`records ${sum} vs usageSummary ${u.totalTokens}`);
  });

  await s.step('CTX-3: the panel shows the totals, by model, by kind, by reply and per day', async () => {
    const usage = await seed.call('GET', `/api/v1/chats/${chatId}/usage`);
    await openPanel();
    const tokens = await tile('conv-tile-tokens');
    if (tokens !== exact(usage.totals.inputTokens + usage.totals.outputTokens)) throw new Error(`tokens tile ${tokens}, server ${JSON.stringify(usage.totals)}`);
    if ((await tile('conv-tile-calls')) !== exact(usage.totals.modelCalls)) throw new Error('model calls differ');
    // An admin sees costs: the tile says none is known, with a way to the prices.
    if ((await tile('conv-tile-cost')) !== '–') throw new Error(`cost tile without prices: ${await tile('conv-tile-cost')}`);
    await page.waitForSelector('[data-testid="conv-set-prices"]', { visible: true });
    const models = await panelRows(page, 'conv-by-model');
    if (models.length !== 1 || models[0].name !== 'mock' || models[0].cells[0] !== exact(usage.byModel[0].modelCalls)) throw new Error(`by model: ${JSON.stringify(models)}`);
    const kinds = await panelRows(page, 'conv-by-kind');
    const names = kinds.map((k) => k.name);
    if (!names.includes('Replies') || !names.includes('Titles, tags and follow-ups')) throw new Error(`by kind: ${names}`);
    for (const k of usage.byKind) {
      const row = kinds.find((r) => r.key === k.kind);
      if (!row || row.cells[1] !== exact(k.inputTokens) || row.cells[2] !== exact(k.outputTokens)) throw new Error(`kind ${k.kind}: ${JSON.stringify(row)}`);
    }
    const byMessage = await panelRows(page, 'conv-by-message');
    if (byMessage.length !== usage.byMessage.length || !byMessage[0].name.startsWith('Reply to “How should I plan')) throw new Error(`by reply: ${JSON.stringify(byMessage)}`);
    await page.waitForSelector('[data-testid="conv-daily-chart"]', { visible: true });
    await sleep(400); // the sheet fades in: measure contrast once it is opaque
    await axe(s, 'usage-panel');
    await noSidewaysScroll(s, 'usage-panel', [320, 390, 1440]);
  });

  await s.step('the admin’s way to the prices', async () => {
    await page.click('[data-testid="conv-set-prices"]');
    await waitPath(s, /^\/admin\/settings$/);
    await page.waitForSelector('[data-testid="as-telemetry-prices"]', { visible: true });
    await s.idle();
  });

  let priced;
  await s.step('CTX-4: with a price the chip and the panel show the cost; "~" while older calls had none', async () => {
    // (Leave the settings page first: it reloads the section when the server says it changed.)
    await s.goto(`/c/${chatId}`, { waitFor: sel.ai });
    await seed.settings('telemetry', { prices: [PRICE] });
    await send(s, 'And what should I pack for it?');
    await waitReplies(s, 2);
    priced = await chipMatches(s, seed, chatId);
    if (priced.costMicros == null || priced.costComplete) throw new Error(`cost after the price: ${JSON.stringify(priced)}`);
    if (!(await chip(page)).includes('~$')) throw new Error(`no "~" on an incomplete cost: ${await chip(page)}`);
    const usage = await seed.call('GET', `/api/v1/chats/${chatId}/usage`);
    await openPanel();
    const shown = await tile('conv-tile-cost');
    if (shown !== `~${cost(usage.totals.costMicros, usage.currency)}`) throw new Error(`cost tile ${shown}, server ${usage.totals.costMicros}`);
    const models = await panelRows(page, 'conv-by-model');
    if (models[0].cells[3] !== `~${cost(usage.byModel[0].costMicros, usage.currency)}`) throw new Error(`model cost ${JSON.stringify(models[0])}`);
    await closePanel();
  });

  await s.step('rule 9: a reply’s details show its tokens in and out and its cost', async () => {
    const thread = await seed.call('GET', `/api/v1/chats/${chatId}/thread`);
    const last = thread.items.at(-1);
    if (last.usage?.costMicros == null) throw new Error(`the priced reply has no cost: ${JSON.stringify(last.usage)}`);
    const rows = await page.$$(sel.ai);
    await rows.at(-1).hover();
    const btn = await rows.at(-1).$('[data-testid="message-usage"]');
    await btn.click();
    await page.waitForSelector('[data-testid="usage-details"]', { visible: true });
    const details = await page.$eval('[data-testid="usage-details"]', (e) => e.innerText);
    for (const want of [`Input tokens\n${exact(last.usage.inputTokens)}`, `Output tokens\n${exact(last.usage.outputTokens)}`, `Cost\n${cost(last.usage.costMicros, 'USD')}`]) {
      if (!details.includes(want)) throw new Error(`details lack "${want}": ${details}`);
    }
    await page.keyboard.press('Escape');
  });

  await s.step('CTX-8: chat.usage.updated keeps the chip live (a reply written in another tab)', async () => {
    const since = Date.now();
    const before = await chip(page);
    const leaf = (await seed.call('GET', `/api/v1/chats/${chatId}`)).activeLeafId;
    await seed.send(chatId, 'One more thing: is the ferry daily?', { parentId: leaf });
    const f = await s.frame((x) => x.event === 'chat.usage.updated' && x.data?.chatId === chatId, { since, what: 'chat.usage.updated' });
    if (typeof f.data.usageSummary?.totalTokens !== 'number') throw new Error(`event payload: ${JSON.stringify(f.data)}`);
    const after = await chipMatches(s, seed, chatId);
    if (chipText(after) === before) throw new Error('the chip did not change');
  });

  await s.step('the panel’s replies open the message in the thread', async () => {
    await s.idle(400);
    const firstReply = (await seed.call('GET', `/api/v1/chats/${chatId}/thread`)).items.find((m) => m.role === 'assistant');
    await openPanel();
    const links = await page.$$('[data-testid="conv-by-message"] [data-testid="usage-row-open"]');
    if (links.length < 3) throw new Error(`${links.length} reply links`);
    // Scroll the thread to the bottom first, so the jump is visible.
    await links[0].click();
    await waitFor(async () => !(await page.$('[data-testid="chat-usage-panel"]')), { what: 'the panel to close' });
    await waitFor(() => new URL(page.url()).search === '', { what: 'the ?message= to go' });
    await waitFor(
      () =>
        page.$eval(`[data-message-id="${firstReply.id}"]`, (e) => {
          const r = e.getBoundingClientRect();
          return e.classList.contains('chat-thread-msg--found') && r.bottom > 0 && r.top < window.innerHeight;
        }),
      { what: 'the first reply in view and marked' },
    );
  });

  let annChat;
  await s.step('CTX-5: people see tokens but no cost while showCostToUsers is off', async () => {
    annChat = await seed.chat({ message: 'Which trail has the best views?' }, ann);
    const u = (await seed.call('GET', `/api/v1/chats/${annChat.id}`, undefined, ann)).usageSummary;
    if (u.costMicros !== null || u.currency !== null) throw new Error(`a user sees costs: ${JSON.stringify(u)}`);
    await signOut(s);
    await signIn(s, ann);
    await s.goto(`/c/${annChat.id}`, { waitFor: sel.ai });
    await chipMatches(s, seed, annChat.id, ann);
    if ((await chip(page)).includes('$')) throw new Error(`cost in a user's chip: ${await chip(page)}`);
    await openPanel();
    if (await page.$('[data-testid="conv-tile-cost"]')) throw new Error('a cost tile for a user without costs');
    if (await page.$('[data-testid="conv-prices-missing"]')) throw new Error('a prices hint for a user without costs');
    const heads = await page.$$eval('[data-testid="conv-by-model"] thead th', (els) => els.map((e) => e.textContent.trim()));
    if (heads.includes('Cost')) throw new Error(`cost column: ${heads}`);
    await closePanel();
    const rows = await page.$$(sel.ai);
    await rows.at(-1).hover();
    await (await rows.at(-1).$('[data-testid="message-usage"]')).click();
    await page.waitForSelector('[data-testid="usage-details"]', { visible: true });
    if ((await page.$eval('[data-testid="usage-details"]', (e) => e.innerText)).includes('Cost')) throw new Error('a reply cost for a user without costs');
    await page.keyboard.press('Escape');
  });

  await s.step('CTX-5: with showCostToUsers on, the same user sees the cost', async () => {
    await seed.settings('telemetry', { showCostToUsers: true });
    await send(s, 'And the best time of day?');
    await waitReplies(s, 2);
    const u = await chipMatches(s, seed, annChat.id, ann);
    if (u.costMicros == null || !(await chip(page)).includes('$')) throw new Error(`no cost for the user: ${JSON.stringify(u)}`);
    await openPanel();
    if (!(await tile('conv-tile-cost'))?.includes('$')) throw new Error('no cost tile');
    if (await page.$('[data-testid="conv-set-prices"]')) throw new Error('a user is offered to set prices');
    await closePanel();
  });
} catch (err) {
  await finish(s, err);
}
await finish(s);
