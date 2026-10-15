#!/usr/bin/env node
// The README screenshots (docs/screenshots/*.webp) and the design reference shots (design/shot-*.png), taken from the
// real app against atrium-server. Every reply in the scenes is a fixed text of ours from a small local model server
// started here (OpenAI-compatible, on an ephemeral port, added as a connection): the test LLM's word list contains a
// word the clean-room check forbids (CLEAN-ROOM.md), so it never writes a reply that is shown. Data is seeded through
// the API only. Run on a fresh backend:
//
//   scripts/backend.sh 22630 start && node scripts/screenshots.mjs http://127.0.0.1:22630 && scripts/backend.sh 22630 stop
//
// Writes docs/screenshots/{chat-1440,chat-390,sources-1440,notes-1440,admin-1440,workspace-1440}.webp and
// design/shot-{empty,chat,collapsed}.png (1440×900) and design/shot-mobile.png (390×844). Fails on console errors
// or failed requests, like the e2e tests (e2e/lib.mjs). SHOTS_OUT=<dir> writes everything there instead.
import fs from 'node:fs';
import http from 'node:http';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { DESKTOP, PHONE, finish, launch, seeder, signIn, sleep, waitFor, waitStill } from '../e2e/lib.mjs';

const ROOT = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');
const base = process.argv[2] || 'http://127.0.0.1:22630';
const DOCS = process.env.SHOTS_OUT || path.join(ROOT, 'docs/screenshots');
const DESIGN = process.env.SHOTS_OUT || path.join(ROOT, 'design');
const MODEL = 'helper-8b';

// --- The scenes' model: fixed replies -----------------------------------------------------------------------------------
const SITE_Q = 'How should I structure a small static site for my trail notes?';
const SITE_A = `Keep it to plain files and one build step:

1. **One Markdown file per trail** in \`trails/\`, with the facts in front matter:

   \`\`\`yaml
   title: Ridge Loop
   distance_km: 11.4
   climb_m: 620
   region: North Hills
   \`\`\`

2. **An index page** grouped by region, generated from the front matter, newest walks first.
3. **Photos next to each page**, resized once at build time so the pages stay light.

Maps and elevation profiles can come later as their own step; the structure above doesn't need to change for them.`;
const WATER_Q = 'When does the spring at Cedar Saddle stop running?';
const WATER_A =
  'Your notes say the spring at Cedar Saddle runs **until late August** [1]. After that, carry all the water for the ' +
  'loop from the trailhead: it is 11.4 km with 620 m of climb, and the east slope is in full sun after 10:00 [1].';
const REPLIES = [
  [/static site/i, SITE_A],
  [/Cedar Saddle/i, WATER_A],
  [/photos/i, 'Resize once at build time: a 1600 px long edge for the page and 400 px for the index, both as WebP.'],
  [/GPX/i, 'Read the track points, add up the distance between them, and plot elevation against distance.'],
  [/sourdough/i, 'In a cold kitchen, give the bulk ferment longer: about 7 hours at 19 °C instead of 4 at 24 °C.'],
  [/meal plan/i, 'Here is a week built around three base recipes, so most evenings need only twenty minutes.'],
  [/rain/i, 'Use the csv module: read each row, convert the millimetres to float, and sum them per month.'],
];
const TASKS = [
  [/\{"title"/, (q) => JSON.stringify({ title: q.replace(/[?.]$/, '').slice(0, 48) })],
  [/\{"tags"/, () => JSON.stringify({ tags: ['planning'] })],
  [/\{"followUps"/, () => JSON.stringify({ followUps: ['How do I add a map to each trail page?', 'Which static site generator fits this?'] })],
  [/\{"queries"/, (q) => JSON.stringify({ queries: [q] })],
];

const textOf = (m) => (typeof m.content === 'string' ? m.content : (m.content || []).map((p) => p.text || '').join(''));
function answer(messages) {
  const all = messages.map(textOf).join('\n');
  const users = messages.filter((m) => m.role === 'user').map(textOf);
  const last = users.at(-1) || '';
  for (const [re, f] of TASKS) if (re.test(all)) return f(SITE_Q);
  for (const [re, reply] of REPLIES) if (re.test(last)) return reply;
  return 'Noted. Tell me a little more and I will help with the next step.';
}

const llm = http.createServer((req, res) => {
  let body = '';
  req.on('data', (c) => (body += c));
  req.on('end', () => {
    const url = new URL(req.url, 'http://x');
    if (req.method === 'GET' && url.pathname === '/v1/models') {
      res.writeHead(200, { 'content-type': 'application/json' });
      res.end(JSON.stringify({ object: 'list', data: [{ id: MODEL, object: 'model', owned_by: 'local' }] }));
      return;
    }
    if (req.method !== 'POST' || url.pathname !== '/v1/chat/completions') {
      res.writeHead(404).end();
      return;
    }
    const r = JSON.parse(body || '{}');
    const text = answer(r.messages || []);
    const usage = { prompt_tokens: 120, completion_tokens: Math.ceil(text.length / 4), total_tokens: 120 + Math.ceil(text.length / 4) };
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

// --- Seed -------------------------------------------------------------------------------------------------------------
const seed = await seeder(base);
await seed.call('POST', '/api/v1/connections', {
  kind: 'openai',
  name: 'Local models',
  baseUrl: `http://127.0.0.1:${llm.address().port}/v1`,
  apiKey: 'local',
  locality: 'local',
});
await waitFor(async () => (await seed.models()).some((m) => m.id === MODEL), { what: `${MODEL} listed`, timeout: 20000 });
// Only the scenes' model is offered (the test LLM's models stay hidden).
for (const m of await seed.models()) {
  const shown = m.id === MODEL;
  await seed.call('PATCH', `/api/v1/models/${encodeURIComponent(m.id)}`, shown ? { access: { everyone: 'read', grants: [] } } : { hidden: true });
}
const nora = await seed.user({ name: 'Nora Quill', email: 'nora@atrium.test', role: 'admin' });
await seed.call('PATCH', '/api/v1/me/settings', { defaultModelIds: [MODEL] }, nora);

const project = (name) => seed.call('POST', '/api/v1/projects', { name }, nora);
const chat = async (title, question, projectId, extra = {}) => {
  const c = await seed.call('POST', '/api/v1/chats', { models: [MODEL], title, ...(projectId ? { projectId } : {}) }, nora);
  const res = await seed.call('POST', `/api/v1/chats/${c.id}/messages`, { parentId: null, content: question, models: [MODEL], ...extra }, nora);
  const run = await seed.waitRun(res.run.id, nora);
  if (run.status !== 'completed') throw new Error(`run for "${title}": ${run.status}`);
  return c;
};
const kitchen = await project('Kitchen');
const trail = await project('Trail guide');
await chat('Weekly meal plan', 'Make me a meal plan for a busy week.');
await chat('Sum rain data by month', 'Python: sum a CSV of daily rain data by month.');
await chat('Sourdough in a cold kitchen', 'Sourdough schedule for a cold kitchen?', kitchen.id);
await chat('Elevation profile from GPX', 'How do I draw an elevation profile from a GPX file?', trail.id);
await chat('Resize trail photos', 'What sizes should the trail photos be?', trail.id);
// The file question: the notes are uploaded, read by the server, attached and cited.
const notes = await seed.file(
  {
    name: 'ridge-loop.md',
    content:
      '# Ridge Loop\n\nDistance 11.4 km, 620 m of climb. Start before 8:00 in summer: the east slope is in full sun after 10:00.\n\n' +
      '## Water\n\nThe spring at Cedar Saddle runs until late August. There is no other water on the loop.\n',
    type: 'text/markdown',
  },
  nora,
);
await waitFor(async () => {
  const f = await seed.call('GET', `/api/v1/files/${notes.id ?? notes.file?.id}`, undefined, nora);
  if (f.status === 'failed') throw new Error(`file: ${f.error}`);
  return !['pending', 'processing', 'uploading'].includes(f.status);
}, { what: 'the notes read', timeout: 60000 });
const water = await chat('Water on the Ridge Loop', WATER_Q, trail.id, { attachments: [{ type: 'file', fileId: notes.id ?? notes.file?.id }] });
const site = await chat('Static site for trail notes', SITE_Q, trail.id);
await seed.call('PATCH', `/api/v1/chats/${site.id}`, { pinned: true }, nora);
const note = await seed.note(
  {
    title: 'Ridge Loop: packing list',
    content:
      '# Ridge Loop: packing list\n\nFor a summer walk, starting before 8:00.\n\n## Water\n\n- 2 litres each: the spring at Cedar Saddle is dry after August\n- Filter for the spring\n\n' +
      '## Clothes\n\n- Sun hat and long sleeves for the east slope\n- Wind layer for the ridge\n\n## Other\n\n- Offline map of the North Hills\n- First-aid kit\n',
  },
  nora,
);
const planner = await seed.call(
  'POST',
  '/api/v1/models',
  {
    kind: 'custom',
    id: 'trail-planner',
    name: 'Trail planner',
    description: 'Plans day walks from your trail notes',
    baseModelId: MODEL,
    systemPrompt: 'You help plan day walks. Use the trail notes you are given, and say when something is missing.',
    params: { temperature: 0.4 },
    suggestions: [{ title: 'Plan a walk', prompt: 'Plan a half-day walk for Saturday' }],
    access: { everyone: 'read', grants: [] },
  },
  nora,
);

// The replies finished while nobody watched: their notifications are read, so the bell shows none.
await seed.call('POST', '/api/v1/notifications/read-all', {}, nora);

// --- Shoot ------------------------------------------------------------------------------------------------------------
const s = await launch(base, { tag: 'screenshots' });
const { page } = s;
fs.mkdirSync(DOCS, { recursive: true });
fs.mkdirSync(DESIGN, { recursive: true });
const ASSISTANT = '[data-testid="message-assistant"]';

async function settle(sel) {
  await page.waitForSelector(sel, { visible: true, timeout: 20000 });
  await s.idle?.();
  await page.evaluate(() => document.fonts.ready);
  await waitStill(s, sel).catch(() => {});
  await page.mouse.move(1, 1);
  await sleep(400);
}
async function shot(file, { type = 'webp' } = {}) {
  await page.screenshot({ path: file, type, ...(type === 'webp' ? { quality: 82 } : {}) });
  console.error(`screenshots: ${path.relative(ROOT, file)}`);
}
async function at(viewport, p, sel) {
  await page.setViewport(viewport);
  await s.goto(p, { waitFor: sel });
  await settle(sel);
}

try {
  await s.step('sign in', () => signIn(s, nora));

  await s.step('a new chat (design: empty)', async () => {
    await at(DESKTOP, '/', '#composer-input');
    await shot(path.join(DESIGN, 'shot-empty.png'), { type: 'png' });
  });

  await s.step('a chat (README and design)', async () => {
    await at(DESKTOP, `/c/${site.id}`, ASSISTANT);
    await shot(path.join(DOCS, 'chat-1440.webp'));
    await shot(path.join(DESIGN, 'shot-chat.png'), { type: 'png' });
  });

  await s.step('the sidebar collapsed (design)', async () => {
    await page.click('[data-testid="sidebar-collapse"]');
    await sleep(500);
    await shot(path.join(DESIGN, 'shot-collapsed.png'), { type: 'png' });
    await page.click('[data-testid="sidebar-collapse"]');
    await sleep(300);
  });

  await s.step('the chat on a phone (README and design)', async () => {
    await at(PHONE, `/c/${site.id}`, ASSISTANT);
    await shot(path.join(DOCS, 'chat-390.webp'));
    await page.setViewport({ ...PHONE, deviceScaleFactor: 1 });
    await settle(ASSISTANT);
    await shot(path.join(DESIGN, 'shot-mobile.png'), { type: 'png' });
  });

  await s.step('an answer from an attached file, sources open (README)', async () => {
    await at(DESKTOP, `/c/${water.id}`, `${ASSISTANT} [data-testid="mr-source-chip"]`);
    await page.click(`${ASSISTANT} [data-testid="mr-source-chip"]`);
    await settle('[data-testid="mr-sources-panel"]');
    await shot(path.join(DOCS, 'sources-1440.webp'));
  });

  await s.step('a note (README)', async () => {
    await at(DESKTOP, `/notes/${note.id}`, '.cm-content');
    await waitFor(() => page.$eval('.cm-content', (e) => /Cedar Saddle/.test(e.innerText)), { what: 'the note text' });
    await sleep(500);
    await shot(path.join(DOCS, 'notes-1440.webp'));
  });

  await s.step('admin settings (README)', async () => {
    await at(DESKTOP, '/admin/settings', 'main form, main [role="tabpanel"], main');
    await sleep(600);
    await shot(path.join(DOCS, 'admin-1440.webp'));
  });

  await s.step('a custom model in the editor (README)', async () => {
    await at(DESKTOP, `/workspace/models/edit/${planner.id}`, '[data-testid="workspace-models-editor"]');
    await shot(path.join(DOCS, 'workspace-1440.webp'));
  });
} catch (err) {
  llm.close();
  await finish(s, err);
}
llm.close();
await finish(s);
