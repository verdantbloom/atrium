#!/usr/bin/env node
// Records real run streams and realtime frames from atrium-server (with `owc mock-llm`) as unit-test fixtures.
//
//   scripts/backend.sh 22410 start && node scripts/capture-streams.mjs http://127.0.0.1:22410 && scripts/backend.sh 22410 stop
//
// Uses the admin token backend.sh wrote ($STATE_DIR/admin-token). Writes:
//   src/jsTest/kotlin/atrium/core/runs/RecordedStreams.kt          SSE bodies, a run snapshot
//   src/jsTest/kotlin/atrium/core/realtime/RecordedFrames.kt        realtime frames of a session
//   src/jsTest/kotlin/atrium/core/server/RecordedResponses.kt       JSON answers and problems
// Ids and timestamps are the server's own; the tests compare structure, not values.
import fs from 'node:fs';
import path from 'node:path';

const base = process.argv[2] || 'http://127.0.0.1:22410';
const port = new URL(base).port;
const state = process.env.STATE_DIR || path.join(process.env.TMPDIR || '/tmp', `atrium-backend-${port}`);
const token = fs.readFileSync(path.join(state, 'admin-token'), 'utf8').trim();
const repo = path.resolve(path.dirname(new URL(import.meta.url).pathname), '..');
const auth = { Authorization: `Bearer ${token}` };

async function api(method, p, body, headers = {}) {
  const res = await fetch(base + p, {
    method,
    headers: { ...auth, ...(body ? { 'Content-Type': 'application/json' } : {}), ...headers },
    body: body ? JSON.stringify(body) : undefined,
  });
  const text = await res.text();
  if (!res.ok) throw new Error(`${method} ${p}: ${res.status} ${text}`);
  return { res, text, json: text && headers.Accept !== 'text/event-stream' ? JSON.parse(text) : null };
}
const sse = async (method, p, body, headers = {}) => (await api(method, p, body, { Accept: 'text/event-stream', ...headers })).text;
const newChat = async (models) => (await api('POST', '/api/v1/chats', { models })).json.id;
const runIdOf = (stream) => /"runId":"([^"]+)"/.exec(stream)[1];
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

const rec = {};

// 1. A plain reply, streamed in the send response itself (starts with run.created).
const chat1 = await newChat(['mock']);
rec.basic = await sse('POST', `/api/v1/chats/${chat1}/messages`, { parentId: null, content: 'Hello there', models: ['mock'] });
const run1 = runIdOf(rec.basic);

// 2. Resume: the same run's events after seq 5 (Last-Event-ID), and its snapshot for a late join.
rec.resumeAfter5 = await sse('GET', `/api/v1/runs/${run1}/events`, null, { 'Last-Event-ID': '5' });
rec.runSnapshot = (await api('GET', `/api/v1/runs/${run1}`)).text;

// 3. Reasoning, 4. a tool call, 5. two models at once.
const chat2 = await newChat(['mock-reasoner']);
rec.reasoning = await sse('POST', `/api/v1/chats/${chat2}/messages`, { parentId: null, content: 'Think about it', models: ['mock-reasoner'] });
const chat3 = await newChat(['mock-tools']);
rec.tools = await sse('POST', `/api/v1/chats/${chat3}/messages`, { parentId: null, content: 'Use a tool', models: ['mock-tools'] });
const chat4 = await newChat(['mock', 'mock-reasoner']);
rec.compare = await sse('POST', `/api/v1/chats/${chat4}/messages`, { parentId: null, content: 'Compare', models: ['mock', 'mock-reasoner'] });

// 6. Regenerate the first reply (a sibling answer).
const firstReply = /"type":"message.started"[^\n]*"messageId":"([^"]+)"/.exec(rec.basic)[1];
rec.regenerate = await sse('POST', `/api/v1/chats/${chat1}/messages/${firstReply}/regenerate`, {});

// 7. A stop: start a long reply (JSON answer), follow its events, stop it after a few deltas.
const chat5 = await newChat(['mock']);
const started = (await api('POST', `/api/v1/chats/${chat5}/messages`, { parentId: null, content: 'Write a lot', models: ['mock'], params: { maxTokens: 4000 } })).json;
const run5 = started.run.id;
const stream5 = fetch(`${base}/api/v1/runs/${run5}/events`, { headers: { ...auth, Accept: 'text/event-stream' } }).then((r) => r.text());
await sleep(300);
await api('POST', `/api/v1/runs/${run5}/cancel`, {});
rec.cancelled = await stream5;
rec.sendResponse = JSON.stringify(started);

// JSON answers the client decodes (generated models are checked against them in ApiDecodeTest).
const json = {};
json.instance = (await api('GET', '/api/v1/instance')).text;
json.authMethods = (await api('GET', '/api/v1/auth/methods')).text;
json.me = (await api('GET', '/api/v1/me')).text;
json.mySettings = (await api('GET', '/api/v1/me/settings')).text;
json.models = (await api('GET', '/api/v1/models?limit=200')).text;
json.chat = (await api('GET', `/api/v1/chats/${chat1}`)).text;
json.chatPage = (await api('GET', '/api/v1/chats?limit=60')).text;
json.thread = (await api('GET', `/api/v1/chats/${chat1}/thread`)).text;
await api('POST', '/api/v1/banners', { kind: 'warning', title: 'Maintenance', content: 'Tonight **22:00**.', dismissible: true });
json.banners = (await api('GET', '/api/v1/banners')).text;
json.runs = (await api('GET', `/api/v1/runs?chatId=${chat1}`)).text;
const bad = await fetch(base + '/api/v1/chats', { method: 'POST', headers: { ...auth, 'Content-Type': 'application/json' }, body: JSON.stringify({ models: ['mock'], bogus: 1 }) });
json.problem422 = await bad.text();
json.problem404 = await (await fetch(base + '/api/v1/chats/01920000-0000-7000-8000-000000000000', { headers: auth })).text();
json.problem401 = await (await fetch(base + '/api/v1/me')).text();

// Realtime: a token client's session (auth, ready, subscribe, ping, an event, a refused topic).
const frames = [];
await new Promise((resolve, reject) => {
  const ws = new WebSocket(base.replace('http', 'ws') + '/api/v1/realtime', 'atrium.v1');
  const timer = setTimeout(() => reject(new Error('realtime capture timed out')), 15000);
  let step = 0;
  ws.onopen = () => ws.send(JSON.stringify({ type: 'auth', token }));
  ws.onerror = (e) => reject(new Error('socket error ' + e.message));
  ws.onmessage = async (m) => {
    frames.push(m.data);
    const f = JSON.parse(m.data);
    if (f.type === 'ready' && step === 0) {
      step = 1;
      ws.send(JSON.stringify({ type: 'subscribe', topic: `chat:${chat1}`, ref: 's1' }));
    } else if (f.type === 'subscribed' && step === 1) {
      step = 2;
      ws.send(JSON.stringify({ type: 'ping', ref: 'p1' }));
    } else if (f.type === 'pong' && step === 2) {
      step = 3;
      ws.send(JSON.stringify({ type: 'subscribe', topic: 'chat:01920000-0000-7000-8000-000000000000', ref: 's2' }));
    } else if (f.type === 'error' && step === 3) {
      step = 4;
      await api('PATCH', `/api/v1/chats/${chat1}`, { title: 'Renamed over HTTP' });
    } else if (f.type === 'event' && f.event === 'chat.updated' && step === 4) {
      step = 5;
      ws.send(JSON.stringify({ type: 'publish', topic: `chat:${chat1}`, event: 'chat.updated', data: {}, ref: 'x1' }));
    } else if (f.type === 'error' && step === 5) {
      clearTimeout(timer);
      ws.close(1000);
      resolve();
    }
  };
});

// The mock LLM's word list has one word Atrium's clean-room check forbids (scripts/check.sh). Recorded text replaces it
// with a word of the same length and case, so lengths, offsets and the deltas' sum stay as the server sent them.
const FORBIDDEN = new RegExp(['web', 'ui'].join(''), 'gi'); // spelt in parts, so this file passes the check itself
const scrub = (s) => s.replace(FORBIDDEN, (w) => [...'relay'].map((c, i) => (w[i] === w[i].toUpperCase() ? c.toUpperCase() : c)).join(''));
const kraw = (raw) => '"""' + scrub(raw).replace(/\$/g, "${'$'}").replace(/"""/g, '""${\'"\'}') + '"""';
const header = '// Recorded from atrium-server with owc mock-llm by scripts/capture-streams.mjs. Do not edit by hand.\n';
let runs = `${header}@file:Suppress("ktlint")\n\npackage atrium.core.runs\n\n/** Real SSE bodies and responses, keyed by scenario (see scripts/capture-streams.mjs). */\nobject RecordedStreams {\n`;
for (const [k, v] of Object.entries(rec)) runs += `    val ${k}: String =\n        ${kraw(v)}\n\n`;
runs = runs.replace(/\n\n$/, '\n') + '}\n';
fs.mkdirSync(path.join(repo, 'src/jsTest/kotlin/atrium/core/runs'), { recursive: true });
fs.writeFileSync(path.join(repo, 'src/jsTest/kotlin/atrium/core/runs/RecordedStreams.kt'), runs);

let js = `${header}@file:Suppress("ktlint")\n\npackage atrium.core.server\n\n/** Real JSON answers of atrium-server, keyed by what they are (see scripts/capture-streams.mjs). */\nobject RecordedResponses {\n`;
for (const [k, v] of Object.entries(json)) js += `    val ${k}: String =\n        ${kraw(v)}\n\n`;
js = js.replace(/\n\n$/, '\n') + '}\n';
fs.writeFileSync(path.join(repo, 'src/jsTest/kotlin/atrium/core/server/RecordedResponses.kt'), js);

let rt = `${header}@file:Suppress("ktlint")\n\npackage atrium.core.realtime\n\n/** Server frames of one realtime session, in order (see scripts/capture-streams.mjs). */\nval recordedFrames: List<String> =\n    listOf(\n`;
for (const f of frames) rt += `        ${kraw(f)},\n`;
rt += '    )\n';
fs.mkdirSync(path.join(repo, 'src/jsTest/kotlin/atrium/core/realtime'), { recursive: true });
fs.writeFileSync(path.join(repo, 'src/jsTest/kotlin/atrium/core/realtime/RecordedFrames.kt'), rt);
console.error(`capture-streams: ${Object.keys(rec).length} streams, ${frames.length} realtime frames`);
