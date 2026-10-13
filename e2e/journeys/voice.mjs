// Journey: voice. The admin sets up speech engines, dictates a message, and has the reply read aloud.
//
// The speech engines are the memories-voice suite's fake OpenAI-compatible engine (STT returns a fixed transcript, TTS
// returns a real WAV tone), run inside this test process on an ephemeral 127.0.0.1 port. The browser only talks to
// the real server routes (/api/v1/audio/*); the microphone is a Web Audio tone (headless Chrome has none).
//
//   1. Admin › Settings › Audio: speech to text = OpenAI-compatible (fake engine, model fake-stt); text to speech =
//      OpenAI-compatible (fake engine, model fake-tts, voice "ember", the whole reply at once); save. The server
//      stores it, and the voice field becomes a list of the engine's voices.                shots voice-admin-audio
//   2. Reload: every audio setting is still in the form (and on the server).
//   3. New chat: dictate (meter and clock while recording)                                  shots voice-dictation
//      -> Done: the engine got the recording, the transcript lands in the composer; nothing is sent yet.
//   4. Send: the transcript is the user message, the mock model's reply streams in and finishes.
//   5. Read aloud on the reply: the speech request carries the reply's text, audio plays, the button turns into
//      Pause/Stop                                                                           shots voice-read-aloud
//      -> Stop: playback stops, "Read aloud" is back.
//   6. Read aloud to the end: the pieces requested are exactly the reply's text; "Read aloud" comes back by itself.
//   7. Reload the chat: the dictated message and the reply are there, and read-aloud still works.
// Each key screen also gets axe and the no-sideways-scroll check.
//
//   node e2e/journeys/voice.mjs http://127.0.0.1:21446
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { api, apiToken, axe, finish, launch, noSidewaysScroll, shots, signIn, sleep, SIZES_3, waitFor, waitPath } from '../lib.mjs';
import { startFakeAudio, TRANSCRIPT, VOICES } from '../memories-voice/fake-audio.js';
import { audioState, instrument } from '../memories-voice/helpers.js';
import { choose, chosen, fill, openSection, saveForm, scrollTo } from '../admin-settings/helpers.js';
import { chatIdOf, replyText, waitReply } from '../chat-thread/lib/thread.mjs';

const HERE = path.dirname(fileURLToPath(import.meta.url));
const SHOTS = process.env.ATRIUM_SHOTS || path.resolve(HERE, '../../../reports/atrium-journeys');
const base = process.argv[2];
const AUDIO = '[data-testid="as-audio-form"]';
const sel = {
  input: '#composer-input',
  send: '[data-testid="composer-send"]',
  user: '[data-testid="message-user"]',
  ai: '[data-testid="message-assistant"]',
};

const s = await launch(base, { tag: 'voice', out: SHOTS });
const { page } = s;
let token;
let fake;
let chatId;
let reply;

// What the page asks the server to speak.
const spoken = [];
page.on('request', (r) => {
  if (r.method() === 'POST' && new URL(r.url()).pathname === '/api/v1/audio/speech') spoken.push(JSON.parse(r.postData() || '{}').input);
});

const phase = () => page.$eval('[data-testid="dictation"]', (e) => e.dataset.phase).catch(() => 'gone');
const inputValue = () => page.$eval(sel.input, (e) => e.value);
const norm = (t) => t.replace(/\s+/g, ' ').trim();
const ttsLabelId = () => page.$$eval(`${AUDIO} label`, (ls) => ls.filter((l) => l.textContent.trim() === 'Engine')[1]?.htmlFor);

/** Start recording and wait until the meter shows and the clock has run for a while. */
async function record(ms = 1500) {
  await page.waitForSelector('[data-testid="dictation-start"]:not([disabled])', { visible: true });
  await page.click('[data-testid="dictation-start"]');
  await page.waitForSelector('[data-testid="dictation-meter"]', { visible: true });
  await sleep(ms);
  if ((await phase()) !== 'recording') throw new Error(`dictation phase: ${await phase()}`);
}

/** Start reading the last reply aloud (if it isn't already) and wait until audio plays. */
async function startReading() {
  await page.waitForSelector(`${sel.ai} [data-testid="read-aloud"], ${sel.ai} [data-testid="read-aloud-pause"]`, { visible: true });
  if (await page.$(`${sel.ai} [data-testid="read-aloud"]`)) {
    await page.hover(sel.ai);
    await page.click(`${sel.ai} [data-testid="read-aloud"]`);
  }
  await page.waitForSelector(`${sel.ai} [data-testid="read-aloud-pause"]`, { visible: true, timeout: 20000 });
  await waitFor(async () => {
    const st = await audioState(s);
    return st && !st.paused && st.time > 0.2;
  }, { what: 'speech audio playing' });
}

/** The audio settings form shows what was saved. */
async function audioFormSaved() {
  if ((await chosen(s, AUDIO, 'Engine')) !== 'openai') throw new Error('speech-to-text engine not kept');
  const field = (id) => page.$eval(id, (e) => e.value);
  if ((await field('#as-audio-stt-openai_api_base_url')) !== fake.url) throw new Error('speech-to-text URL not kept');
  if ((await field('#as-audio-stt-model')) !== 'fake-stt') throw new Error('speech-to-text model not kept');
  if ((await page.$eval(`[id="${await ttsLabelId()}"]`, (e) => e.value)) !== 'openai') throw new Error('text-to-speech engine not kept');
  if ((await field('#as-audio-tts-openai_api_base_url')) !== fake.url) throw new Error('text-to-speech URL not kept');
  if ((await field('#as-audio-tts-model')) !== 'fake-tts') throw new Error('text-to-speech model not kept');
  await waitFor(async () => (await chosen(s, AUDIO, 'Voice')) === 'ember', { what: 'voice list with ember chosen' });
  const options = await page.$$eval('[id="as-audio-tts-voice"] option', (os) => os.map((o) => o.value).filter(Boolean));
  if (options.join(',') !== VOICES.map((v) => v.id).join(',')) throw new Error(`voices offered: ${options}`);
  if ((await chosen(s, AUDIO, 'Speak in pieces of')) !== 'none') throw new Error('split mode not kept');
}

let err;
try {
  await s.step('start the fake speech engine', async () => {
    token = await apiToken(base);
    fake = await startFakeAudio(0);
    await instrument(s);
  });

  await s.step('admin sets up speech to text and text to speech', async () => {
    await signIn(s);
    await openSection(s, 'audio');
    await choose(s, AUDIO, 'Engine', 'openai'); // the first "Engine" is speech to text
    await fill(s, '#as-audio-stt-openai_api_base_url', fake.url);
    await fill(s, '#as-audio-stt-openai_api_key', 'fake-key');
    await fill(s, '#as-audio-stt-model', 'fake-stt');
    await page.select(`[id="${await ttsLabelId()}"]`, 'openai');
    await fill(s, '#as-audio-tts-openai_api_base_url', fake.url);
    await fill(s, '#as-audio-tts-openai_api_key', 'fake-key');
    await fill(s, '#as-audio-tts-model', 'fake-tts');
    await fill(s, '#as-audio-tts-voice', 'ember');
    await choose(s, AUDIO, 'Speak in pieces of', 'none');
    await saveForm(s, 'audio');
    const cfg = await api(base, token, 'GET', '/api/v1/audio/config');
    const want = { stt: { ENGINE: 'openai', OPENAI_API_BASE_URL: fake.url, MODEL: 'fake-stt' }, tts: { ENGINE: 'openai', OPENAI_API_BASE_URL: fake.url, MODEL: 'fake-tts', VOICE: 'ember', SPLIT_ON: 'none' } };
    for (const part of ['stt', 'tts']) {
      for (const [k, v] of Object.entries(want[part])) if (cfg[part][k] !== v) throw new Error(`${part}.${k} = ${cfg[part][k]}, want ${v}`);
    }
    // Saved: the server asks the engine for its voices, and the voice becomes a choice.
    await audioFormSaved();
  });

  await s.step('the audio settings survive a reload', async () => {
    await openSection(s, 'audio');
    await audioFormSaved();
    await shots(s, SHOTS, 'voice-admin-audio', {
      sizes: SIZES_3,
      prepare: async (size) => {
        await page.waitForSelector(AUDIO, { visible: true });
        await waitFor(async () => (await chosen(s, AUDIO, 'Voice')) === 'ember', { what: 'voice list' });
        // Narrow screens: show the text-to-speech part (engine, voice list, pieces).
        if (size !== '1440') await scrollTo(s, '#as-audio-tts-openai_api_base_url');
        await page.mouse.move(5, 5);
      },
    });
    await openSection(s, 'audio');
    await audioFormSaved();
    await axe(s, 'voice-admin-audio');
    await noSidewaysScroll(s, 'voice-admin-audio');
  });

  await s.step('new chat: dictate a message', async () => {
    await s.goto('/', { waitFor: sel.input });
    await s.idle(300);
    await page.waitForSelector('[data-testid="dictation-start"][aria-label="Dictate"]', { visible: true });
    await record();
    const time = await page.$eval('[data-testid="dictation-time"]', (e) => e.textContent);
    if (!/^0:0[1-9]$/.test(time)) throw new Error(`recording clock shows ${time}`);
    await shots(s, SHOTS, 'voice-dictation', {
      sizes: SIZES_3,
      prepare: async () => {
        await page.waitForSelector(sel.input, { visible: true });
        if ((await phase()) !== 'recording') await record(1100);
      },
    });
    if ((await phase()) !== 'recording') await record(800);
    await page.mouse.move(5, 5); // no tooltip left over from the click
    await axe(s, 'voice-dictation');
    await noSidewaysScroll(s, 'voice-dictation', [320, 390, 768, 1440]);
    if ((await phase()) !== 'recording') await record(800);
  });

  await s.step('done: the transcript lands in the composer', async () => {
    fake.clear();
    await page.click('[data-testid="dictation-done"]');
    await waitFor(async () => (await inputValue()) === TRANSCRIPT, { what: 'transcript in the composer' });
    await waitFor(async () => (await phase()) === 'idle', { what: 'dictation idle' });
    const [upload] = fake.requests('POST /v1/audio/transcriptions');
    if (!upload || upload.model !== 'fake-stt' || upload.size < 500) throw new Error(`engine got ${JSON.stringify(upload)}`);
    if ((await page.$$(sel.user)).length) throw new Error('the message was sent without asking');
    const mic = await page.evaluate(() => window.__mic);
    if (mic.live !== 0) throw new Error(`microphone still live: ${mic.live}`);
  });

  await s.step('send: the reply streams in', async () => {
    await page.waitForSelector(`${sel.send}:not([disabled])`, { visible: true });
    await page.click(sel.send);
    await waitPath(s, /^\/c\/[^/]+$/, 20000);
    chatId = chatIdOf(s);
    await waitFor(() => page.$$eval(sel.user, (els, t) => els.length === 1 && els[0].innerText.includes(t), TRANSCRIPT), { what: 'dictated message sent' });
    // Streaming: part of the reply shows while the row is still marked as streaming.
    const partial = await waitFor(
      async () => {
        const t = await replyText(s, -1);
        const streaming = await page.$$eval(sel.ai, (els) => els.length === 1 && els[0].dataset.streaming === 'true');
        return streaming && t.split(/\s+/).length >= 3 ? t : null;
      },
      { timeout: 20000, interval: 50, what: 'reply streaming' },
    );
    await waitReply(s, 1);
    if ((await replyText(s, -1)).length <= partial.length) throw new Error('the reply did not grow while streaming');
    await s.idle();
    if ((await inputValue()) !== '') throw new Error('composer not cleared');
    const chat = await waitFor(async () => {
      const c = (await api(base, token, 'GET', `/api/v1/chats/${chatId}`)).chat;
      const m = c.history?.messages?.[c.history.currentId];
      return m?.role === 'assistant' && m.done !== false && m.content ? c : null;
    }, { what: 'reply stored' });
    reply = chat.history.messages[chat.history.currentId].content;
    if (norm(await replyText(s, -1)) !== norm(reply)) throw new Error('reply on screen differs from the stored one');
  });

  await s.step('read the reply aloud, then stop', async () => {
    spoken.splice(0);
    fake.clear();
    await startReading();
    // The server asked the engine (with the admin's voice and model) for the reply's text.
    if (!spoken.length || !norm(reply).startsWith(norm(spoken[0]))) throw new Error(`first speech piece is not the reply's start: ${JSON.stringify(spoken[0])}`);
    const upstream = fake.requests('POST /v1/audio/speech')[0]?.body;
    if (!upstream || upstream.input !== spoken[0] || upstream.voice !== 'ember' || upstream.model !== 'fake-tts') {
      throw new Error(`engine got ${JSON.stringify(upstream)?.slice(0, 200)}`);
    }
    await page.waitForSelector(`${sel.ai} [data-testid="read-aloud-stop"]`, { visible: true });
    await shots(s, SHOTS, 'voice-read-aloud', { sizes: SIZES_3, prepare: async () => {
      await startReading();
      await page.mouse.move(5, 5);
    } });
    await startReading();
    await axe(s, 'voice-read-aloud');
    await noSidewaysScroll(s, 'voice-read-aloud');
    await startReading();
    await page.click(`${sel.ai} [data-testid="read-aloud-stop"]`);
    await page.waitForSelector(`${sel.ai} [data-testid="read-aloud"]`, { visible: true });
    const st = await audioState(s);
    if (!st.paused || st.src) throw new Error(`audio not stopped: ${JSON.stringify(st)}`);
  });

  await s.step('read aloud to the end: all of the reply is spoken', async () => {
    spoken.splice(0);
    await startReading();
    await page.waitForSelector(`${sel.ai} [data-testid="read-aloud"]`, { visible: true, timeout: 60000 });
    if (await page.$(`${sel.ai} [data-testid="read-aloud-stop"]`)) throw new Error('still reading');
    // "The whole reply at once" (long replies are cut at spaces into a few requests).
    if (norm(spoken.join(' ')) !== norm(reply)) throw new Error(`spoken: ${JSON.stringify(spoken).slice(0, 300)}`);
    if (!(await audioState(s)).paused) throw new Error('audio still playing');
  });

  await s.step('reload the chat: message, reply and read-aloud are still there', async () => {
    await s.navigating(() => page.reload({ waitUntil: 'domcontentloaded' }));
    await page.waitForSelector(`${sel.ai} [data-testid="read-aloud"]`, { visible: true });
    const user = await page.$$eval(sel.user, (els) => els.map((e) => e.innerText));
    if (user.length !== 1 || !user[0].includes(TRANSCRIPT)) throw new Error(`user messages: ${JSON.stringify(user)}`);
    if (norm(await replyText(s, -1)) !== norm(reply)) throw new Error('reply changed after reload');
    spoken.splice(0);
    await startReading();
    if (!norm(reply).startsWith(norm(spoken[0] ?? '-'))) throw new Error(`speech after reload: ${JSON.stringify(spoken[0])}`);
    await page.click(`${sel.ai} [data-testid="read-aloud-stop"]`);
    await page.waitForSelector(`${sel.ai} [data-testid="read-aloud"]`, { visible: true });
  });
} catch (e) {
  err = e;
}
await fake?.close();
await finish(s, err);
