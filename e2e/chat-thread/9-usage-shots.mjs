// chat-thread e2e (9): the screens of conversation usage, context and summaries, for the report (1440 and 390). Every
// reply comes from a small OpenAI-compatible model server of ours started here (ephemeral port, added as a
// connection): it answers with fixed texts, reports token usage and a context window of 6,000 tokens in its model
// list (rule 14: source `provider`), so no screenshot shows the test LLM's words (CLEAN-ROOM.md). Also checks what
// the screens claim against the server: the provider's window, a summary made of our model's fixed text.
import http from 'node:http';
import { DESKTOP, axe, finish, launch, seeder, shots, signIn, sleep, waitFor } from '../lib.mjs';
import { importChat, reply, sel, send, waitReplies } from './lib/thread.mjs';
import { USAGE_FAILS, USAGE_SHOTS, chipMatches, chipSel, openMeter, settled } from './lib/usage.mjs';

const MODEL = 'trail-guide';
const WINDOW = 6000;
const SUMMARY = [
  'Trip',
  '- Three-day coast walk from the harbour to the lighthouse, about 14 km a day, in late May.',
  '- Huts booked for nights one and two; the second hut has no water, carry 3 litres from the spring.',
  'Decisions',
  '- Boots instead of trail shoes: the ground is rocky after the second bridge.',
  '- Start before 8:00 because the wind picks up in the afternoon.',
  'Open',
  '- Whether the ferry back runs on Sundays.',
].join('\n');
const REPLIES = [
  [/pack/i, 'Pack light: a rain shell, a warm layer, 3 litres of water capacity, a head torch, and blister plasters. Boots matter more than anything else on the rocky part.'],
  [/rain/i, 'If it rains, keep the cliff path for the morning and take the inland track after the quarry: it is longer by 2 km but sheltered.'],
  [/hardest/i, 'Day two is the hardest: the climb past the quarry and the rocky ground after the second bridge, with no water until the hut.'],
  [/easiest/i, 'Day three is the easiest: mostly flat along the dunes, with the lighthouse in sight from midday.'],
];
const textOf = (m) => (typeof m.content === 'string' ? m.content : (m.content || []).map((p) => p.text || '').join(''));
function answer(messages) {
  const all = messages.map(textOf).join('\n');
  if (/You keep a running summary of a conversation/.test(all)) return SUMMARY;
  if (/\{"title"/.test(all)) return JSON.stringify({ title: 'Coast walk' });
  const last = messages.filter((m) => m.role === 'user').map(textOf).at(-1) || '';
  for (const [re, r] of REPLIES) if (re.test(last)) return r;
  return 'Noted. Tell me a little more and I will help with the next step.';
}
const llm = http.createServer((req, res) => {
  let body = '';
  req.on('data', (c) => (body += c));
  req.on('end', () => {
    const url = new URL(req.url, 'http://x');
    if (req.method === 'GET' && url.pathname === '/v1/models') {
      res.writeHead(200, { 'content-type': 'application/json' });
      res.end(JSON.stringify({ object: 'list', data: [{ id: MODEL, object: 'model', owned_by: 'local', context_length: WINDOW }] }));
      return;
    }
    if (req.method !== 'POST' || url.pathname !== '/v1/chat/completions') {
      res.writeHead(404).end();
      return;
    }
    const r = JSON.parse(body || '{}');
    const messages = r.messages || [];
    const text = answer(messages);
    const prompt = Math.ceil(messages.map(textOf).join('').length / 4) + 4 * messages.length;
    const usage = { prompt_tokens: prompt, completion_tokens: Math.ceil(text.length / 4), total_tokens: prompt + Math.ceil(text.length / 4) };
    const id = `cmpl-${Date.now()}`;
    if (!r.stream) {
      res.writeHead(200, { 'content-type': 'application/json' });
      res.end(JSON.stringify({ id, object: 'chat.completion', model: MODEL, choices: [{ index: 0, message: { role: 'assistant', content: text }, finish_reason: 'stop' }], usage }));
      return;
    }
    res.writeHead(200, { 'content-type': 'text/event-stream', 'cache-control': 'no-cache' });
    const chunk = (delta, finish = null, extra = {}) =>
      res.write(`data: ${JSON.stringify({ id, object: 'chat.completion.chunk', model: MODEL, choices: [{ index: 0, delta, finish_reason: finish }], ...extra })}\n\n`);
    chunk({ role: 'assistant', content: '' });
    for (const piece of text.match(/[\s\S]{1,12}/g)) chunk({ content: piece });
    chunk({}, 'stop', r.stream_options?.include_usage ? { usage } : {});
    res.end('data: [DONE]\n\n');
  });
});
await new Promise((r) => llm.listen(0, '127.0.0.1', r));

const s = await launch(process.argv[2], { tag: 'chat-thread:usage-shots', out: USAGE_FAILS });
const { page } = s;
const ONLY_DESKTOP = [['1440', DESKTOP]];

const day = (i) =>
  `Day ${i}: from the harbour we follow the cliff path past the lighthouse and the old quarry, stop for water at the ` +
  `spring below the ridge and reach the hut before dark. The ground is rocky after the second bridge and the wind ` +
  `picks up in the afternoon, so we start before eight. `;

try {
  const seed = await seeder(s.BASE);
  await seed.call('POST', '/api/v1/connections', { kind: 'openai', name: 'Local models', baseUrl: `http://127.0.0.1:${llm.address().port}/v1`, apiKey: 'local', locality: 'local' });
  await waitFor(async () => (await seed.models()).some((m) => m.id === MODEL), { what: `${MODEL} listed`, timeout: 20000 });
  for (const m of await seed.models()) {
    await seed.call('PATCH', `/api/v1/models/${encodeURIComponent(m.id)}`, m.id === MODEL ? { access: { everyone: 'read', grants: [] } } : { hidden: true });
  }
  await seed.settings('tasks', { titleEnabled: false, tagsEnabled: false, followUpsEnabled: false });
  await seed.settings('telemetry', { prices: [{ model: MODEL, inputPerMillion: 3, outputPerMillion: 15, cachedInputPerMillion: null, perUnit: 0 }] });
  const nora = await seed.user({ name: 'Nora Quill', role: 'admin' });
  await seed.call('PATCH', '/api/v1/me/settings', { defaultModelIds: [MODEL] }, nora);
  const guide = (await seed.models()).find((m) => m.id === MODEL);
  if (guide.contextWindow !== WINDOW || guide.contextWindowSource !== 'provider') throw new Error(`${MODEL}: ${guide.contextWindow} ${guide.contextWindowSource}`);
  // Other people's conversations for the admin's report.
  const ann = await seed.user({ name: 'Ann Lindqvist' });
  const tom = await seed.user({ name: 'Tom Okafor' });
  for (const [who, title, q] of [
    [ann, 'Ferry times on Sundays', 'Does the ferry back run on Sundays?'],
    [tom, 'Packing list for the hut', 'What should I pack for the hut?'],
  ]) {
    const c = await seed.call('POST', '/api/v1/chats', { models: [MODEL], title }, who);
    await seed.send(c.id, q, { model: MODEL }, who);
  }

  await s.step('sign in', () => signIn(s, nora));

  let chatId;
  await s.step('a chat with its usage in the top bar and the context meter by the composer', async () => {
    await s.goto('/', { waitFor: sel.input });
    await send(s, 'What should I pack for a three-day coast walk?');
    await waitReplies(s, 1);
    chatId = new URL(page.url()).pathname.split('/')[2];
    await seed.call('PATCH', `/api/v1/chats/${chatId}`, { title: 'Packing for the coast walk' }, nora);
    await send(s, 'And if it rains?');
    await waitReplies(s, 2);
    await chipMatches(s, seed, chatId, nora);
    await s.idle();
    await shots(s, USAGE_SHOTS, 'usage-chat', { prepare: () => page.waitForSelector('[data-testid="context-meter"]', { visible: true }) });
  });

  await s.step('the conversation usage panel', async () => {
    const open = async () => {
      await page.waitForSelector(chipSel, { visible: true });
      if (!(await page.$('[data-testid="chat-usage"]'))) await page.click(chipSel);
      await page.waitForSelector('[data-testid="conv-daily-chart"]', { visible: true });
      await s.idle(300);
    };
    await open();
    await sleep(400);
    await axe(s, 'usage-panel-shot');
    await shots(s, USAGE_SHOTS, 'usage-panel', { prepare: open });
    await page.keyboard.press('Escape');
  });

  const longId = await importChat(seed, nora, {
    title: 'Coast walk, day by day',
    models: [MODEL],
    turns: Array.from({ length: 16 }, (_, i) => {
      const text = [day(i + 1), day(i + 1), day(i + 1), day(i + 1)].join('\n\n');
      return [`What happens on day ${i + 1}?`, reply({ content: text, parts: [{ type: 'text', text }], model: MODEL, modelName: MODEL })];
    }),
  });

  await s.step('the meter’s breakdown past the trigger', async () => {
    const ctx = await seed.call('GET', `/api/v1/chats/${longId}/context`, undefined, nora);
    if (ctx.window !== WINDOW || ctx.windowSource !== 'provider' || ctx.nextAction !== 'summarize') throw new Error(`context: ${JSON.stringify(ctx)}`);
    await s.goto(`/c/${longId}`, { waitFor: sel.ai });
    const prepare = async () => {
      await page.waitForSelector(sel.ai, { visible: true });
      await waitFor(async () => Number(await page.$eval('[data-testid="context-meter"]', (e) => e.dataset.total)) === ctx.used, { what: 'the measure' });
      await openMeter(page);
      await page.waitForSelector('[data-testid="context-status"]', { visible: true });
    };
    await prepare();
    await shots(s, USAGE_SHOTS, 'context-meter', { prepare });
    await page.keyboard.press('Escape');
  });

  await s.step('the reply summarises; the divider in the thread', async () => {
    await send(s, 'Which day is the hardest?');
    await waitReplies(s, 17, { timeout: 40000 });
    const list = (await seed.call('GET', `/api/v1/chats/${longId}/context/summary`, undefined, nora)).items;
    if (list.length !== 1 || list[0].text !== SUMMARY) throw new Error(`summaries: ${JSON.stringify(list.map((x) => x.text.slice(0, 40)))}`);
    const prepare = async () => {
      const d = await page.waitForSelector('[data-testid="summary-divider"]', { visible: true });
      await d.evaluate((e) => e.scrollIntoView({ block: 'center' }));
      await sleep(300);
    };
    await prepare();
    await shots(s, USAGE_SHOTS, 'summary-divider', { prepare });
  });

  await s.step('the summary dialog', async () => {
    const prepare = async () => {
      if (!(await page.$('[data-testid="summary-text"]'))) {
        const d = await page.waitForSelector('[data-testid="summary-view"]', { visible: true });
        await d.evaluate((e) => e.scrollIntoView({ block: 'center' }));
        await d.evaluate((e) => e.click());
      }
      await page.waitForSelector('[data-testid="summary-text"]', { visible: true });
      await s.idle(300);
    };
    await prepare();
    await shots(s, USAGE_SHOTS, 'summary-dialog', { prepare });
    await page.keyboard.press('Escape');
  });

  await s.step('summaries off: the reply says the oldest messages were left out', async () => {
    await seed.call('PATCH', `/api/v1/chats/${longId}`, { contextSummaryEnabled: false }, nora);
    await seed.call('DELETE', `/api/v1/chats/${longId}/context/summary`, undefined, nora);
    let replies = 17;
    const ask = async () => {
      await page.waitForSelector(sel.ai, { visible: true });
      await s.idle(300);
      await send(s, 'And the easiest day?');
      replies += 1;
      await waitReplies(s, replies, { timeout: 40000 });
      const w = await page.waitForSelector('[data-testid="message-warnings"]', { visible: true });
      await w.evaluate((e) => e.scrollIntoView({ block: 'center' }));
      await sleep(300);
    };
    await ask();
    // The warning belongs to the reply as it is written (the phone shot reloads the page: ask once more there).
    await shots(s, USAGE_SHOTS, 'drop-warning', { prepare: async (size) => size === '390' && ask() });
  });

  await s.step('Admin › Usage › Conversations and one conversation’s usage', async () => {
    for (const c of (await seed.call('GET', '/api/v1/chats?limit=50', undefined, nora)).items) await settled(seed, c.id, nora);
    await s.goto('/admin/usage/chats', { waitFor: '[data-testid="conv-report-row"]' });
    await s.idle();
    await shots(s, USAGE_SHOTS, 'admin-conversations', { prepare: () => page.waitForSelector('[data-testid="conv-report-row"]', { visible: true }) });
    const open = async () => {
      if (!(await page.$('[data-testid="admin-chat-usage"]'))) {
        await page.waitForSelector('[data-testid="conv-report-open"]', { visible: true });
        const rows = await page.$$('[data-testid="conv-report-row"]');
        for (const r of rows) if ((await r.evaluate((e) => e.innerText)).includes('Ann Lindqvist')) await (await r.$('[data-testid="conv-report-open"]')).click();
      }
      await page.waitForSelector('[data-testid="admin-chat-usage"] [data-testid="chat-usage"]', { visible: true });
      await s.idle(300);
    };
    await open();
    await shots(s, USAGE_SHOTS, 'admin-chat-usage', { prepare: open });
    await page.keyboard.press('Escape');
  });

  await s.step('Settings › My usage › Conversations', async () => {
    await s.goto('/settings/usage', { waitFor: '[data-testid="my-usage"]' });
    const prepare = async () => {
      const t = await page.waitForSelector('[data-testid="my-conversations"]', { visible: true });
      await t.evaluate((e) => e.scrollIntoView({ block: 'center' }));
      await s.idle(300);
    };
    await prepare();
    await shots(s, USAGE_SHOTS, 'my-conversations', { prepare });
  });

  await s.step('Admin › Settings › Conversations', async () => {
    await s.goto('/admin/settings?section=conversations', { waitFor: '[data-testid="as-conv-summaries"]' });
    await s.idle();
    await shots(s, USAGE_SHOTS, 'admin-settings-conversations', { prepare: () => page.waitForSelector('[data-testid="as-conv-summaries"]', { visible: true }) });
  });

  await s.step('the sidebar: a chat’s cost on hover, search results by cost', async () => {
    await s.goto(`/c/${chatId}`, { waitFor: sel.ai });
    const row = `a[data-chat-id="${longId}"]`;
    await page.waitForSelector(row, { visible: true });
    await page.hover(row);
    await page.waitForSelector(`${row} [data-testid="sidebar-chat-usage"]`, { visible: true });
    await shots(s, USAGE_SHOTS, 'sidebar-usage-hover', { sizes: ONLY_DESKTOP, prepare: () => page.hover(row) });
    const search = async (size) => {
      if (size === '390') {
        if (!(await page.$('.shell[data-drawer="open"]'))) await page.click('[data-testid="drawer-open"]');
        await page.waitForSelector('.shell[data-drawer="open"]');
      }
      const box = await page.waitForSelector('[data-testid="sidebar-search"]', { visible: true });
      if ((await box.evaluate((e) => e.value)) !== 'coast') {
        await box.evaluate((e) => e.focus());
        await page.keyboard.type('coast');
      }
      await page.waitForSelector('[data-testid="sidebar-results-by-cost"]', { visible: true });
      if ((await page.$eval('[data-testid="sidebar-results-by-cost"]', (b) => b.getAttribute('aria-pressed'))) !== 'true') {
        await page.$eval('[data-testid="sidebar-results-by-cost"]', (b) => b.click());
      }
      await s.idle(300);
    };
    await search('1440');
    await shots(s, USAGE_SHOTS, 'sidebar-search-cost', { prepare: search });
  });

  await s.step('Admin › Models: the window and where it comes from', async () => {
    const P = 'admin-connections-models';
    await s.goto('/admin/models', { waitFor: `[data-testid="${P}-model-row"][data-model-id="${MODEL}"]` });
    const open = async () => {
      if (!(await page.$(`[data-testid="${P}-model-dialog"]`))) {
        await page.waitForSelector(`[data-testid="${P}-model-row"][data-model-id="${MODEL}"]`, { visible: true });
        await page.$eval(`[data-testid="${P}-model-row"][data-model-id="${MODEL}"] [data-testid="${P}-model-edit"]`, (b) => b.click());
      }
      const f = await page.waitForSelector(`#${P}-model-contextWindow`, { visible: true });
      await f.evaluate((e) => e.scrollIntoView({ block: 'center' }));
      const hint = await page.$eval(`#${P}-model-contextWindow-hint`, (e) => e.textContent);
      if (!hint.startsWith('Now 6,000 tokens, reported by the connection.')) throw new Error(`hint: ${hint}`);
      await sleep(200);
    };
    await open();
    await shots(s, USAGE_SHOTS, 'model-window', { prepare: open });
    await page.keyboard.press('Escape');
  });
} catch (err) {
  await finish(s, err);
}
llm.close();
await finish(s);
