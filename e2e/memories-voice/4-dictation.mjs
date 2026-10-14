// memories-voice e2e, part 4: dictation in the composer (features/audio.md rules 1–3, 17). The server's `openai`
// speech-to-text engine points at a fake transcription service on <port>+2; the page gets a microphone that hums, so
// the browser's real MediaRecorder records and the server reads the real container.
//   - the microphone in the composer; toggle mode: record (level and time), "Done, transcribe", the text joins the draft
//   - AUDIO-2 (client): the language, model and prompt chosen in Settings › Voice go with the recording
//   - Escape cancels; "Send after dictation" sends the message
//   - push-to-talk: hold (pointer or Space) while speaking; a tap is not a recording
//   - AUDIO-8: a failing service is explained; AUDIO-5: without `chat.stt` there is no microphone
//
//   node e2e/memories-voice/4-dictation.mjs http://127.0.0.1:22450
import { axe, finish, launch, noSidewaysScroll, seeder, signIn, signOut, sleep, waitFor } from '../lib.mjs';
import { choose, expectToast, fill, flip, shotsKeep } from '../auth-screens/lib/util.mjs';
import { openTab } from '../settings-account/helpers.js';
import { fakeMicrophone, startFakeStt, TRANSCRIPT } from './fake-stt.js';

const base = process.argv[2];
const stt = await startFakeStt(Number(new URL(base).port) + 2);
const s = await launch(base, { tag: 'memories-voice/dictation' });
const { page } = s;
const seed = await seeder(s.BASE);
await page.evaluateOnNewDocument(fakeMicrophone);
const draft = () => page.$eval('#composer-input', (e) => e.value);
const phase = () => page.$eval('[data-testid="dictation"]', (e) => e.getAttribute('data-phase')).catch(() => null);

async function newChat() {
  await s.goto('/', { waitFor: '[data-testid="dictation"]' });
  await s.idle(300);
}

async function record(ms = 1500) {
  await page.click('[data-testid="dictation-start"]');
  await waitFor(async () => (await phase()) === 'recording', { what: 'recording' });
  await sleep(ms);
}

try {
  await seed.shareModels();
  await seed.settings('audio', { stt: { engine: 'openai', model: 'whisper-1', models: ['whisper-large'], openai: { baseUrl: stt.url, apiKey: 'fake-stt-key' } } });
  const dee = await seed.user({ name: 'Dee Dictates' });

  await s.step('the composer has a microphone, inside its form', async () => {
    await signIn(s, dee);
    await newChat();
    await page.waitForSelector('[data-testid="composer"] [data-testid="dictation-start"]', { visible: true });
    await axe(s, 'composer-dictation');
  });

  await s.step('toggle mode: record, see the level and time, transcribe into the draft', async () => {
    await page.type('#composer-input', 'Note:');
    await record(1800);
    await page.waitForSelector('[data-testid="dictation-meter"]', { visible: true });
    const time = await page.$eval('[data-testid="dictation-time"]', (e) => e.textContent);
    if (!/^0:0[1-9]$/.test(time)) throw new Error(`time ${time}`);
    await shotsKeep(s, 'dictation-recording');
    await noSidewaysScroll(s, 'dictation-recording', [320, 390, 1440]);
    const before = stt.requests.length;
    await page.click('[data-testid="dictation-done"]');
    await waitFor(async () => (await draft()) === `Note: ${TRANSCRIPT}`, { what: 'the transcript in the draft' });
    const req = stt.requests[before];
    if (req.fields.model !== 'whisper-1' || req.fields.language || req.fields.prompt) throw new Error(`fields ${JSON.stringify(req.fields)}`);
    if (!/^audio\/(webm|ogg)/.test(req.fields.file.type) || req.fields.file.size < 1000 || req.auth !== 'Bearer fake-stt-key') throw new Error(`file ${JSON.stringify(req)}`);
    if ((await phase()) !== 'idle') throw new Error('not idle');
  });

  await s.step('AUDIO-2: the language, model and prompt from Settings › Voice go with it', async () => {
    await openTab(s, 'voice', '[data-testid="voice-dictation"]');
    await choose(page, 'dictation-language', 'de');
    await choose(page, 'dictation-model', 'whisper-large');
    await fill(page, '#dictation-prompt', 'Atrium, Kokoro');
    await page.click('[data-testid="dictation-prompt-save"]');
    await waitFor(async () => (await page.evaluate(async () => (await (await fetch('/api/v1/me/settings')).json()).dictation)).prompt === 'Atrium, Kokoro', { what: 'prompt stored' });
    await shotsKeep(s, 'voice-dictation');
    await newChat();
    const before = stt.requests.length;
    await record();
    await page.click('[data-testid="dictation-done"]');
    await waitFor(() => stt.requests.length > before, { what: 'the service is asked' });
    const f = stt.requests[before].fields;
    if (f.language !== 'de' || f.model !== 'whisper-large' || f.prompt !== 'Atrium, Kokoro') throw new Error(`fields ${JSON.stringify(f)}`);
    await waitFor(async () => (await draft()) === TRANSCRIPT, { what: 'transcript' });
  });

  await s.step('Escape cancels a recording', async () => {
    await fill(page, '#composer-input', '');
    const before = stt.requests.length;
    await record(600);
    await page.keyboard.press('Escape');
    await expectToast(page, /Dictation cancelled/);
    await waitFor(async () => (await phase()) === 'idle', { what: 'idle' });
    await sleep(500);
    if (stt.requests.length !== before) throw new Error('a cancelled recording was sent');
  });

  await s.step('"Send after dictation" sends the message', async () => {
    await seed.call('PATCH', '/api/v1/me/settings', { dictation: { autoSend: true } }, dee);
    await newChat();
    await record();
    await page.click('[data-testid="dictation-done"]');
    await page.waitForSelector('[data-testid="message-user"]', { visible: true, timeout: 20000 });
    const sentText = await page.$eval('[data-testid="message-user"]', (e) => e.textContent);
    if (sentText !== TRANSCRIPT) throw new Error(`sent ${sentText}`);
    await seed.call('PATCH', '/api/v1/me/settings', { dictation: { autoSend: false } }, dee);
  });

  await s.step('push-to-talk: hold the microphone (pointer, then Space) while speaking', async () => {
    await seed.call('PATCH', '/api/v1/me/settings', { dictation: { mode: 'push_to_talk' } }, dee);
    await newChat();
    await page.waitForSelector('[data-testid="dictation-hold"]', { visible: true });
    const box = await (await page.$('[data-testid="dictation-hold"]')).boundingBox();
    await page.mouse.move(box.x + box.width / 2, box.y + box.height / 2);
    await page.mouse.down();
    await waitFor(async () => (await phase()) === 'recording', { what: 'recording while held' });
    await sleep(1200);
    await page.mouse.up();
    await waitFor(async () => (await draft()) === TRANSCRIPT, { what: 'transcript after release' });
    await fill(page, '#composer-input', '');
    await page.focus('[data-testid="dictation-hold"]');
    await page.keyboard.down('Space');
    await waitFor(async () => (await phase()) === 'recording', { what: 'recording while Space is held' });
    await sleep(1200);
    await page.keyboard.up('Space');
    await waitFor(async () => (await draft()) === TRANSCRIPT, { what: 'transcript after Space' });
  });

  await s.step('push-to-talk: a tap is not a recording', async () => {
    const before = stt.requests.length;
    await page.click('[data-testid="dictation-hold"]');
    await expectToast(page, /Hold the microphone while you speak/);
    await sleep(400);
    if (stt.requests.length !== before) throw new Error('a tap was sent');
    await seed.call('PATCH', '/api/v1/me/settings', { dictation: { mode: 'toggle' } }, dee);
  });

  await s.step('AUDIO-8: a failing service is explained', async () => {
    await newChat();
    stt.failNext();
    s.expectHttp(502, /^\/api\/v1\/audio\/transcriptions$/, 'POST');
    await record();
    await page.click('[data-testid="dictation-done"]');
    await expectToast(page, /transcription service didn't answer/);
    await waitFor(async () => (await phase()) === 'idle', { what: 'idle' });
  });

  await s.step('AUDIO-5: without chat.stt there is no microphone', async () => {
    await seed.call('PATCH', '/api/v1/permissions/defaults', { permissions: { 'chat.stt': false } });
    await signOut(s);
    await signIn(s, dee);
    await s.goto('/', { waitFor: '[data-testid="composer"]' });
    await s.idle(300);
    if (await page.$('[data-testid="dictation"]')) throw new Error('the microphone is offered');
    await openTab(s, 'voice', '[data-testid="voice-settings"]');
    await waitFor(async () => /hasn't enabled dictation/.test(await page.evaluate(() => document.body.innerText)), { what: 'notice' });
  });

  await finish(s);
} catch (err) {
  await finish(s, err);
} finally {
  await stt.close();
}
