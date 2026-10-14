// memories-voice e2e, part 2: reading aloud with the built-in engine (Kokoro, real model files; 2-read-aloud.env).
//   - read aloud under a reply: preparing → playing (audio streamed through Web Audio) → pause / resume / stop; to the
//     end by itself; the request carries the cleaned text, fastStart and wav (rules 4, 7, 11)
//   - the user's voice and speed are used; a custom model's own voice wins unless turned off (rule 18)
//   - "play while it arrives" off: the whole piece is fetched and played by an <audio> element
//   - the reading history keeps what was read (rule 17); "Read again"
//   - read the selection (Alt+Shift+R) and stop (Alt+Shift+S); "Read new replies aloud" reads a reply as it finishes
//   - AUDIO-23: the daily character limit is explained; AUDIO-15: with the `browser` engine the browser speaks
//
//   node e2e/memories-voice/2-read-aloud.mjs http://127.0.0.1:22450   (with 2-read-aloud.env)
import { axe, finish, launch, seeder, signIn, waitFor } from '../lib.mjs';
import { expectToast, shotsKeep } from '../auth-screens/lib/util.mjs';
import { openTab } from '../settings-account/helpers.js';
import { fakeSpeechSynthesis, nextAudio, readClick, readState, recordAudio } from './helpers.js';

const s = await launch(process.argv[2], { tag: 'memories-voice/read-aloud' });
const { page } = s;
const seed = await seeder(s.BASE);
const sent = recordAudio(page);
// "Stop" cuts off speech that is still streaming (the server then stops synthesising, AUDIO-33).
s.expectAbort(/^\/api\/v1\/audio\/(speech|voices\/preview)$/, 'POST');

async function openChat(id) {
  await s.goto(`/c/${id}`, { waitFor: '[data-testid="message-assistant"] [data-testid="read-aloud"]' });
  await s.idle(300);
}

try {
  await seed.shareModels();
  const rae = await seed.user({ name: 'Rae Reader' });
  const chat = await seed.chat({ title: 'Read me', message: 'Say something' }, rae);
  const thread = await seed.call('GET', `/api/v1/chats/${chat.id}/thread`, undefined, rae);
  const reply = thread.items.find((m) => m.role === 'assistant');

  await s.step('the reply has a Read aloud button', async () => {
    await signIn(s, rae);
    await openChat(chat.id);
    await axe(s, 'chat-read-aloud');
  });

  await s.step('reading starts, streams, pauses, resumes and stops', async () => {
    const since = sent.length;
    await readClick(page, 'read-aloud');
    const req = await nextAudio(sent, 'speech', since);
    if (req.body.format !== 'wav' || req.body.fastStart !== true || req.body.voice || req.body.speed !== 1) throw new Error(`request ${JSON.stringify(req.body)}`);
    if (!reply.content.startsWith(req.body.text.slice(0, 10))) throw new Error(`text ${req.body.text}`);
    await waitFor(async () => (await readState(page)) === 'playing', { what: 'playing', timeout: 30000 });
    await shotsKeep(s, 'read-aloud-playing');
    await readClick(page, 'read-aloud-pause');
    await waitFor(async () => (await readState(page)) === 'paused', { what: 'paused' });
    await readClick(page, 'read-aloud-resume');
    await waitFor(async () => (await readState(page)) === 'playing', { what: 'playing again' });
    await readClick(page, 'read-aloud-stop');
    await waitFor(async () => (await readState(page)) === 'idle', { what: 'stopped' });
  });

  await s.step('a reading plays to its end by itself', async () => {
    await readClick(page, 'read-aloud');
    await waitFor(async () => (await readState(page)) === 'playing', { what: 'playing', timeout: 30000 });
    await waitFor(async () => (await readState(page)) === 'idle', { what: 'finished by itself', timeout: 60000 });
  });

  await s.step('rule 17: the reading history has it; "Read again" reads it', async () => {
    await openTab(s, 'voice', '[data-testid="voice-history-list"]');
    const entries = await page.$$eval('[data-testid="voice-history-entry"]', (els) => els.map((e) => e.innerText));
    if (entries.length !== 1 || !entries[0].includes(reply.content.slice(0, 12))) throw new Error(`history: ${entries}`);
    const since = sent.length;
    await page.click('[data-testid="voice-history-read"]');
    await nextAudio(sent, 'speech', since);
    await page.waitForSelector('[data-testid="voice-history"] [data-testid="read-aloud-stop"]', { visible: true });
    await page.click('[data-testid="voice-history"] [data-testid="read-aloud-stop"]');
  });

  await s.step('the user\'s voice and speed are used', async () => {
    await seed.call('PATCH', '/api/v1/me/settings', { voice: { voiceId: 'bf_emma', speed: 1.5 } }, rae);
    await openChat(chat.id);
    const since = sent.length;
    await readClick(page, 'read-aloud');
    const req = await nextAudio(sent, 'speech', since);
    if (req.body.voice !== 'bf_emma' || req.body.speed !== 1.5) throw new Error(`request ${JSON.stringify(req.body)}`);
    await readClick(page, 'read-aloud-stop');
  });

  await s.step('rule 18: a custom model\'s own voice wins, unless the user turns that off', async () => {
    await seed.call('POST', '/api/v1/models', { kind: 'custom', id: 'narrator', name: 'Narrator', baseModelId: 'mock', voice: { voiceId: 'am_adam', speed: 0.75 }, access: { everyone: 'read', grants: [] } });
    const other = await seed.chat({ title: 'Narrated', message: 'Tell me', model: 'narrator' }, rae);
    await openChat(other.id);
    let since = sent.length;
    await readClick(page, 'read-aloud');
    let req = await nextAudio(sent, 'speech', since);
    if (req.body.voice !== 'am_adam' || req.body.speed !== 0.75) throw new Error(`model voice: ${JSON.stringify(req.body)}`);
    await readClick(page, 'read-aloud-stop');
    await seed.call('PATCH', '/api/v1/me/settings', { voice: { useModelVoices: false } }, rae);
    await openChat(other.id);
    since = sent.length;
    await readClick(page, 'read-aloud');
    req = await nextAudio(sent, 'speech', since);
    if (req.body.voice !== 'bf_emma' || req.body.speed !== 1.5) throw new Error(`user voice: ${JSON.stringify(req.body)}`);
    await readClick(page, 'read-aloud-stop');
  });

  await s.step('"play while it arrives" off: whole pieces through an <audio> element', async () => {
    await seed.call('PATCH', '/api/v1/me/settings', { voice: { streamingPlayback: false, speed: 1 } }, rae);
    await openChat(chat.id);
    const since = sent.length;
    await readClick(page, 'read-aloud');
    const req = await nextAudio(sent, 'speech', since);
    if (req.body.format) throw new Error(`format sent: ${req.body.format}`);
    await waitFor(async () => (await readState(page)) === 'playing', { what: 'playing', timeout: 30000 });
    await readClick(page, 'read-aloud-stop');
    await seed.call('PATCH', '/api/v1/me/settings', { voice: { streamingPlayback: true } }, rae);
  });

  await s.step('Alt+Shift+R reads the selected text, Alt+Shift+S stops', async () => {
    await openChat(chat.id);
    await page.evaluate(() => {
      const el = document.querySelector('[data-testid="message-user"]');
      const r = document.createRange();
      r.selectNodeContents(el);
      const sel = window.getSelection();
      sel.removeAllRanges();
      sel.addRange(r);
    });
    const since = sent.length;
    await page.keyboard.down('Alt');
    await page.keyboard.down('Shift');
    await page.keyboard.press('KeyR');
    await page.keyboard.up('Shift');
    await page.keyboard.up('Alt');
    const req = await nextAudio(sent, 'speech', since);
    if (req.body.text !== 'Say something') throw new Error(`selection: ${req.body.text}`);
    await page.waitForSelector('[data-testid="now-reading"][data-status="playing"]', { visible: true, timeout: 30000 });
    await shotsKeep(s, 'now-reading');
    await page.keyboard.down('Alt');
    await page.keyboard.down('Shift');
    await page.keyboard.press('KeyS');
    await page.keyboard.up('Shift');
    await page.keyboard.up('Alt');
    await waitFor(async () => !(await page.$('[data-testid="now-reading"]')), { what: 'stopped by the shortcut' });
  });

  await s.step('"Read new replies aloud" reads a reply as soon as it finishes', async () => {
    await seed.call('PATCH', '/api/v1/me/settings', { voice: { autoRead: true } }, rae);
    await openChat(chat.id);
    const since = sent.length;
    await page.type('#composer-input', 'One more please');
    await page.click('[data-testid="composer-send"]');
    const req = await nextAudio(sent, 'speech', since, 40000);
    await waitFor(async () => (await page.$$('[data-testid="message-assistant"]')).length === 2, { what: 'the second reply' });
    const second = await page.$$eval('[data-testid="message-assistant"] [data-testid="message-render"]', (els) => els[1].textContent);
    if (!second.startsWith(req.body.text.slice(0, 10))) throw new Error(`auto-read ${req.body.text} vs ${second}`);
    await waitFor(async () => (await readState(page, 1)) !== 'idle', { what: 'reading the new reply' });
    await readClick(page, 'read-aloud-stop', 1);
    await seed.call('PATCH', '/api/v1/me/settings', { voice: { autoRead: false } }, rae);
  });

  await s.step('AUDIO-23: the daily limit is explained', async () => {
    await seed.settings('audio', { tts: { dailyCharsPerUser: 5, cacheEnabled: false } });
    await openChat(chat.id);
    s.expectHttp(429, /^\/api\/v1\/audio\/speech$/, 'POST');
    await readClick(page, 'read-aloud');
    await expectToast(page, /today's reading-aloud limit/);
    await waitFor(async () => (await readState(page)) === 'idle', { what: 'back to idle' });
    await seed.settings('audio', { tts: { dailyCharsPerUser: 0, cacheEnabled: true } });
  });

  await s.step('AUDIO-15: with the browser engine the browser speaks, the server is not asked', async () => {
    await seed.settings('audio', { tts: { engine: 'browser' } });
    await page.evaluateOnNewDocument(fakeSpeechSynthesis);
    await openChat(chat.id);
    const since = sent.length;
    await readClick(page, 'read-aloud');
    await waitFor(async () => (await page.evaluate(() => window.__spoken?.length)) > 0, { what: 'the browser speaks' });
    const spoken = await page.evaluate(() => window.__spoken[0]);
    if (!reply.content.startsWith(spoken.text.slice(0, 10)) || spoken.rate !== 1) throw new Error(`spoken ${JSON.stringify(spoken)}`);
    await waitFor(async () => (await readState(page)) === 'idle', { what: 'done', timeout: 30000 });
    if (sent.slice(since).some((x) => x.kind === 'speech')) throw new Error('the server was asked to speak');
  });

  await finish(s);
} catch (err) {
  await finish(s, err);
}
