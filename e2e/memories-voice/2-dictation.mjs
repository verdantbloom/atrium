// Dictation in the composer: record (level meter and clock), cancel (button and Escape), transcribe through the
// server's STT engine (a fake OpenAI-compatible engine), auto-send after dictation, and a blocked microphone.
import { launch, signIn, shots, axe, noSidewaysScroll, apiToken, api, finish, waitFor, sleep } from '../lib.mjs';
import { TRANSCRIPT } from './fake-audio.js';
import { SHOTS, sel, expectToast, openTab, load, press, toggleState, uiSettings, useFakeAudio, resetAudioEngine, instrument } from './helpers.js';

const base = process.argv[2];
const s = await launch(base, { tag: 'memories-voice:dictation', out: SHOTS });
const { page } = s;
const AUTO = 'Send after dictation';
const phase = () => page.$eval('[data-testid="dictation"]', (e) => e.dataset.phase);
const inputValue = () => page.$eval(sel.input, (e) => e.value);

/** Start recording and wait until the meter shows sound and the clock runs. */
async function record(minMs = 1200) {
  await page.waitForSelector('[data-testid="dictation-start"]:not([disabled])', { visible: true });
  await page.click('[data-testid="dictation-start"]');
  await page.waitForSelector('[data-testid="dictation-meter"]', { visible: true });
  await sleep(minMs);
}

let err;
let token;
let fake;
try {
  token = await apiToken(base);
  fake = await useFakeAudio(base, token);
  await api(base, token, 'POST', '/api/v1/users/user/settings/update', { ui: { ...(await uiSettings(base, token)), speech: { speed: 1, autoSend: false } } });
  await instrument(s);

  await s.step('sign in', () => signIn(s));

  await s.step('the microphone sits in the composer', async () => {
    await load(s, '/', sel.input);
    await page.waitForSelector('[data-testid="dictation-start"][aria-label="Dictate"]', { visible: true });
    if ((await phase()) !== 'idle') throw new Error('not idle');
  });

  await s.step('record: level meter and clock while recording', async () => {
    await record(1500);
    if ((await phase()) !== 'recording') throw new Error(`phase ${await phase()}`);
    const time = await page.$eval('[data-testid="dictation-time"]', (e) => e.textContent);
    if (!/^0:0[1-9]$/.test(time)) throw new Error(`clock shows ${time}`);
    const bars = await page.$$eval('.memories-voice-meter-bar', (els) => els.map((e) => new DOMMatrix(getComputedStyle(e).transform).d));
    if (!bars.some((v) => v > 0.3)) throw new Error(`meter shows no level: ${bars}`);
    const mic = await page.evaluate(() => window.__mic);
    if (mic.live !== 1) throw new Error(`microphone tracks live: ${mic.live}`);
    await axe(s, 'dictation-recording');
    await shots(s, SHOTS, 'dictation-recording', {
      prepare: async () => {
        await page.waitForSelector(sel.input, { visible: true });
        if ((await phase()) !== 'recording') await record(1100);
      },
    });
    await noSidewaysScroll(s, 'dictation-recording', [320, 390, 1440]);
  });

  await s.step('cancel with the button: nothing is sent, the microphone is released', async () => {
    if ((await phase().catch(() => 'gone')) !== 'recording') {
      await load(s, '/', sel.input);
      await record(600);
    }
    fake.clear();
    await page.click('[data-testid="dictation-cancel"]');
    await expectToast(s, /Dictation cancelled/);
    await waitFor(async () => (await phase()) === 'idle', { what: 'idle' });
    await sleep(300);
    if (fake.requests().length) throw new Error('a transcription was requested');
    const mic = await page.evaluate(() => window.__mic);
    if (mic.live !== 0) throw new Error(`microphone still live: ${mic.live}`);
  });

  await s.step('Escape cancels too', async () => {
    await record(500);
    await page.keyboard.press('Escape');
    await waitFor(async () => (await phase()) === 'idle', { what: 'idle after Escape' });
    if (fake.requests().length) throw new Error('a transcription was requested');
  });

  await s.step('done: the recording is transcribed into the message', async () => {
    fake.clear();
    await page.click(sel.input);
    await page.type(sel.input, 'Note:');
    await record(1500);
    await page.click('[data-testid="dictation-done"]');
    await waitFor(async () => (await inputValue()).includes(TRANSCRIPT), { what: 'transcript in the composer' });
    if ((await inputValue()) !== `Note: ${TRANSCRIPT}`) throw new Error(`composer has ${JSON.stringify(await inputValue())}`);
    const [upload] = fake.requests('POST /v1/audio/transcriptions');
    // The server got our WebM/Opus recording and passed it on to the engine.
    if (!upload || upload.size < 500 || upload.model !== 'fake-stt') throw new Error(`upstream got ${JSON.stringify(upload)}`);
    if (!/\.(webm|mp3)$/.test(upload.filename)) throw new Error(`upstream filename ${upload.filename}`);
    await waitFor(async () => (await phase()) === 'idle', { what: 'idle' });
    // Nothing was sent: the user reviews the text first.
    if ((await page.$$(sel.user)).length) throw new Error('the message was sent');
  });

  await s.step('voice settings: turn on "Send after dictation"', async () => {
    await openTab(s, 'voice', '[data-testid="voice-settings"]');
    const before = await toggleState(s, AUTO);
    if (before.on) throw new Error('should start off');
    await page.click(`button[role="switch"][aria-label="${AUTO}"]`);
    await waitFor(async () => (await uiSettings(base, token)).speech?.autoSend === true, { what: 'ui.speech.autoSend saved' });
  });

  await s.step('with auto-send the transcript is sent as a message', async () => {
    await load(s, '/', sel.input);
    await record(1200);
    await page.click('[data-testid="dictation-done"]');
    await waitFor(() => page.$$eval(sel.user, (els, text) => els.some((e) => e.innerText.includes(text)), TRANSCRIPT), { timeout: 20000, what: 'message sent' });
    await waitFor(() => page.$$eval(sel.ai, (els) => els.length === 1 && els[0].dataset.streaming === 'false'), { timeout: 30000, what: 'reply done' });
    if ((await inputValue()) !== '') throw new Error('composer not cleared');
    // Docked composer under the thread: dictation works there too.
    await page.waitForSelector('[data-testid="dictation-start"]', { visible: true });
    await api(base, token, 'POST', '/api/v1/users/user/settings/update', { ui: { ...(await uiSettings(base, token)), speech: { speed: 1, autoSend: false } } });
  });

  await s.step('a blocked microphone is explained', async () => {
    await load(s, '/', sel.input);
    await page.evaluate(() => {
      window.__micMode = 'deny';
    });
    await page.click('[data-testid="dictation-start"]');
    await expectToast(s, /Microphone access is blocked/);
    if ((await phase()) !== 'idle') throw new Error('should stay idle');
    await page.evaluate(() => {
      window.__micMode = '';
    });
  });

  await s.step('a failing transcription engine shows the server message', async () => {
    s.expectHttp(500, /^\/api\/v1\/audio\/transcriptions$/, 'POST');
    s.expectHttp(400, /^\/api\/v1\/audio\/transcriptions$/, 'POST');
    const cfg = await api(base, token, 'GET', '/api/v1/audio/config');
    await api(base, token, 'POST', '/api/v1/audio/config/update', { ...cfg, stt: { ...cfg.stt, OPENAI_API_BASE_URL: 'http://127.0.0.1:9/v1' } });
    await load(s, '/', sel.input);
    await record(800);
    await page.click('[data-testid="dictation-done"]');
    await expectToast(s, /Couldn't transcribe/);
    await waitFor(async () => (await phase()) === 'idle', { what: 'idle' });
    if ((await inputValue()) !== '') throw new Error('nothing should be added');
  });
} catch (e) {
  err = e;
}
await fake?.close();
await resetAudioEngine(base, token).catch(() => {});
await finish(s, err);
