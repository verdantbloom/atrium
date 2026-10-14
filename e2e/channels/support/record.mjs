// Records real atrium-server answers and realtime frames of the channels area into the unit-test fixtures
// (src/jsTest/kotlin/atrium/features/channels/ChannelsRecorded.kt). Run against a fresh backend with channels on:
//   ATRIUM_GENERAL_CHANNELS_ENABLED=true scripts/backend.sh 22540 start
//   node e2e/channels/support/record.mjs http://127.0.0.1:22540
import fs from 'node:fs';
import path from 'node:path';
import { seeder, sleep, waitFor } from '../../lib.mjs';

const BASE = (process.argv[2] || '').replace(/\/$/, '');
if (!BASE) throw new Error('usage: node record.mjs <base-url>');
const seed = await seeder(BASE);
await seed.shareModels();
const bea = await seed.user({ name: 'Bea Fixture' });

/** A realtime connection authenticated with a token (non-browser clients, realtime.md §2). */
async function socket(token) {
  const ws = new WebSocket(BASE.replace(/^http/, 'ws') + '/api/v1/realtime', ['atrium.v1']);
  const frames = [];
  ws.onmessage = (m) => frames.push(JSON.parse(m.data));
  await new Promise((r) => (ws.onopen = r));
  ws.send(JSON.stringify({ type: 'auth', token }));
  await waitFor(() => frames.find((f) => f.type === 'ready'), { what: 'ready' });
  return { ws, frames, send: (f) => ws.send(JSON.stringify(f)) };
}

const channel = await seed.call('POST', '/api/v1/channels', {
  name: '#Release-Team',
  description: 'Release coordination.',
  access: { everyone: 'none', grants: [{ principalType: 'user', principalId: bea.id, level: 'write' }] },
});
const admin = await socket(seed.token);
const other = await socket(await seed.tokenOf(bea));
for (const s of [admin, other]) s.send({ type: 'subscribe', topic: `channel:${channel.id}`, ref: 'sub' });
await waitFor(() => admin.frames.find((f) => f.type === 'subscribed') && other.frames.find((f) => f.type === 'subscribed'), { what: 'subscribed' });

const top = await seed.call('POST', `/api/v1/channels/${channel.id}/messages`, {
  content: `Hello <@user:${bea.id}>, <@model:mock> please summarise.`,
});
const reply = await seed.call('POST', `/api/v1/channels/${channel.id}/messages`, { content: 'A reply in the thread.', parentId: top.id }, bea);
await waitFor(() => admin.frames.find((f) => f.event === 'channel.message_updated' && f.data.message.author.type === 'model' && f.data.message.status === 'complete'), {
  timeout: 30000,
  what: 'model reply',
});
const reactions = await seed.call('PUT', `/api/v1/channels/${channel.id}/messages/${top.id}/reactions/${encodeURIComponent('👍')}`, undefined, bea);
other.send({ type: 'publish', topic: `channel:${channel.id}`, event: 'channel.typing', data: { channelId: channel.id, parentId: null } });
await waitFor(() => admin.frames.find((f) => f.event === 'channel.typing'), { what: 'typing' });
await waitFor(() => admin.frames.find((f) => f.event === 'channel.reaction_changed'), { what: 'reaction' });
const replies = await seed.call('GET', `/api/v1/channels/${channel.id}/messages/${top.id}/replies`);
const readState = await seed.call('PUT', `/api/v1/channels/${channel.id}/read`, { lastReadMessageId: top.id }, bea);
const asBea = await seed.call('GET', `/api/v1/channels/${channel.id}`, undefined, bea);
const asOwner = await seed.call('GET', `/api/v1/channels/${channel.id}`);
await sleep(300);

const frame = (pred) => JSON.stringify(admin.frames.find(pred));
const out = {
  channel: ['`GET /channels/{id}` as the owner (a user grant with `write`).', JSON.stringify(asOwner)],
  channelAsWriter: ['The same channel as Bea, a writer (writers see `access`; readers get null).', JSON.stringify(asBea)],
  replies: ['`GET …/messages/{id}/replies`: the model reply (complete) and a reply by Bea, oldest first.', JSON.stringify(replies)],
  reactions: ['`PUT …/reactions/👍` as Bea.', JSON.stringify(reactions)],
  readState: ['`PUT /channels/{id}/read` as Bea.', JSON.stringify(readState)],
  created: ['`channel.message_created` of the top-level message (mentions Bea and `mock`).', frame((f) => f.event === 'channel.message_created' && f.data.message.id === top.id)],
  modelCreated: ['`channel.message_created` of the model reply placeholder (streaming, in the thread).', frame((f) => f.event === 'channel.message_created' && f.data.message.author.type === 'model')],
  delta: ['The first `channel.message_delta`.', frame((f) => f.event === 'channel.message_delta')],
  modelDone: ['`channel.message_updated` of the finished model reply.', frame((f) => f.event === 'channel.message_updated' && f.data.message.author.type === 'model' && f.data.message.status === 'complete')],
  reactionChanged: ['`channel.reaction_changed` (Bea added 👍).', frame((f) => f.event === 'channel.reaction_changed')],
  typing: ['`channel.typing` relayed from Bea.', frame((f) => f.event === 'channel.typing')],
};
const esc = (s) => s.replace(/\$/g, '${"$"}');
let kt = '// Recorded from atrium-server (prebuilt, main) with owc mock-llm by e2e/channels/support/record.mjs. Do not edit by hand.\n';
kt += '@file:Suppress("ktlint")\n\npackage atrium.features.channels\n\n/** Real answers and realtime frames of atrium-server for the channels area. */\nobject ChannelsRecorded {\n';
kt += `    /** Ids: the top-level message, Bea's reply, Bea. */\n    const val topId: String = "${top.id}"\n    const val replyId: String = "${reply.id}"\n    const val beaId: String = "${bea.id}"\n    const val adminId: String = "${channel.owner.id}"\n\n`;
for (const [k, [doc, json]] of Object.entries(out)) kt += `    /** ${doc} */\n    val ${k}: String = """${esc(json)}"""\n\n`;
kt = kt.replace(/\n\n$/, '\n') + '}\n';
const target = path.join(path.dirname(new URL(import.meta.url).pathname), '../../../src/jsTest/kotlin/atrium/features/channels/ChannelsRecorded.kt');
fs.mkdirSync(path.dirname(target), { recursive: true });
fs.writeFileSync(target, kt);
console.log(`wrote ${target}`);
admin.ws.close();
other.ws.close();
