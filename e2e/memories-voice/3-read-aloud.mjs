// Read-aloud on replies (play, pause, resume, stop; one reply at a time) and Settings › Voice (voices from the server's
// engine, speed, sample), through the real /api/v1/audio routes with a fake OpenAI-compatible engine behind them.
import { launch, signIn, shots, axe, noSidewaysScroll, apiToken, api, finish, waitFor, sleep } from '../lib.mjs';
import { SHOTS, sel, expectToast, openTab, load, choose, uiSettings, seedChat, useFakeAudio, resetAudioEngine, instrument, audioState } from './helpers.js';

const base = process.argv[2];
const s = await launch(base, { tag: 'memories-voice:read-aloud', out: SHOTS });
const { page } = s;

const ANSWER = [
  '## Watering plan',
  '',
  'Water the **tomatoes** deeply on Fridays, early in the morning before the sun is high.',
  'Check the soil with a finger first; if it is still damp two centimetres down, wait a day.',
  '',
  '```python',
  'print("this code is not read aloud")',
  '```',
  '',
  'Mulch keeps the moisture in during hot weeks [1].',
].join('\n');

const button = (id) => page.$(`${sel.ai} [data-testid="${id}"]`);
// What Atrium asks the server to speak (the server caches audio per text, so the engine may not see repeats).
const spoken = [];
page.on('request', (r) => {
  if (r.method() === 'POST' && new URL(r.url()).pathname === '/api/v1/audio/speech') spoken.push(JSON.parse(r.postData() || '{}'));
});
const speechRequests = () => spoken.slice();
const clearSpoken = () => spoken.splice(0);

let err;
let token;
let fake;
try {
  token = await apiToken(base);
  fake = await useFakeAudio(base, token);
  await api(base, token, 'POST', '/api/v1/users/user/settings/update', { ui: { ...(await uiSettings(base, token)), speech: { speed: 1, autoSend: false } } });
  const chatId = await seedChat(base, token, { title: 'Garden watering', question: 'How should I water my garden?', answer: ANSWER });
  await instrument(s);

  await s.step('sign in', () => signIn(s));

  await s.step('replies offer "Read aloud"', async () => {
    await load(s, `/c/${chatId}`, `${sel.ai} [data-testid="read-aloud"]`);
  });

  await s.step('play: the reply is spoken piece by piece, without markup or code', async () => {
    clearSpoken();
    await page.click(`${sel.ai} [data-testid="read-aloud"]`);
    await page.waitForSelector(`${sel.ai} [data-testid="read-aloud-pause"]`, { visible: true, timeout: 20000 });
    await waitFor(async () => {
      const a = await audioState(s);
      return a && !a.paused && a.time > 0.2;
    }, { what: 'audio playing' });
    const sent = speechRequests();
    if (sent.length < 1) throw new Error('no speech request');
    const first = sent[0];
    if (first.voice !== undefined || !first.input.startsWith('Watering plan. Water the tomatoes deeply')) throw new Error(`first piece: ${JSON.stringify(first)}`);
    // The next piece is fetched while the first one plays.
    await waitFor(() => speechRequests().length >= 2, { what: 'next piece prefetched' });
    const second = speechRequests()[1].input;
    if (!second.startsWith('Check the soil')) throw new Error(`second piece: ${second}`);
    await axe(s, 'read-aloud-playing');
  });

  await s.step('pause and resume', async () => {
    await page.click(`${sel.ai} [data-testid="read-aloud-pause"]`);
    await page.waitForSelector(`${sel.ai} [data-testid="read-aloud-resume"]`, { visible: true });
    const paused = await audioState(s);
    if (!paused.paused) throw new Error('audio still playing');
    await sleep(600);
    const still = await audioState(s);
    if (Math.abs(still.time - paused.time) > 0.05) throw new Error('time moved while paused');
    await page.focus(`${sel.ai} [data-testid="read-aloud-resume"]`);
    await page.keyboard.press('Enter');
    await page.waitForSelector(`${sel.ai} [data-testid="read-aloud-pause"]`, { visible: true });
    await waitFor(async () => {
      const a = await audioState(s);
      return !a.paused && a.time > still.time;
    }, { what: 'playing again' });
  });

  await s.step('stop', async () => {
    await page.click(`${sel.ai} [data-testid="read-aloud-stop"]`);
    await page.waitForSelector(`${sel.ai} [data-testid="read-aloud"]`, { visible: true });
    const a = await audioState(s);
    if (!a.paused || a.src) throw new Error(`audio not stopped: ${JSON.stringify(a)}`);
    // Code blocks and citation marks were never sent to the engine.
    const all = speechRequests().map((b) => b.input).join(' ');
    if (/print\(|```|\[1\]|\*\*|##/.test(all)) throw new Error(`markup was spoken: ${all}`);
  });

  await s.step('the whole reply plays to the end', async () => {
    clearSpoken();
    await page.click(`${sel.ai} [data-testid="read-aloud"]`);
    await page.waitForSelector(`${sel.ai} [data-testid="read-aloud-pause"]`, { visible: true, timeout: 20000 });
    await shots(s, SHOTS, 'read-aloud', {
      prepare: async () => {
        await page.waitForSelector(`${sel.ai} [data-testid="read-aloud"], ${sel.ai} [data-testid="read-aloud-pause"]`, { visible: true });
        if (await button('read-aloud')) {
          await page.click(`${sel.ai} [data-testid="read-aloud"]`);
          await page.waitForSelector(`${sel.ai} [data-testid="read-aloud-pause"]`, { visible: true, timeout: 20000 });
        }
        await page.mouse.move(5, 5);
      },
    });
    // After the screenshots (which reload the page) it plays once more, to the end this time.
    clearSpoken();
    if (await button('read-aloud')) await page.click(`${sel.ai} [data-testid="read-aloud"]`);
    await page.waitForSelector(`${sel.ai} [data-testid="read-aloud-pause"]`, { visible: true, timeout: 20000 });
    await page.waitForSelector(`${sel.ai} [data-testid="read-aloud"]`, { visible: true, timeout: 40000 });
    const pieces = speechRequests().map((b) => b.input);
    if (pieces.length < 3 || !pieces[pieces.length - 1].includes('Mulch keeps the moisture in during hot weeks.')) {
      throw new Error(`pieces: ${JSON.stringify(pieces)}`);
    }
  });

  await s.step('voice settings list the engine\'s voices; choose voice and speed', async () => {
    await openTab(s, 'voice', '[data-testid="voice-select"] select:not([disabled])');
    const options = await page.$$eval('[data-testid="voice-select"] option', (els) => els.map((e) => [e.value, e.textContent]));
    const expected = JSON.stringify([['', 'Server default (ember)'], ['ember', 'Ember'], ['harbor', 'Harbor']]);
    if (JSON.stringify(options) !== expected) throw new Error(`options ${JSON.stringify(options)}`);
    await choose(s, 'voice-select', 'harbor');
    await waitFor(async () => (await uiSettings(base, token)).speech?.voice === 'harbor', { what: 'voice saved' });
    await choose(s, 'voice-speed', '1.5');
    await waitFor(async () => (await uiSettings(base, token)).speech?.speed === 1.5, { what: 'speed saved' });
    await sleep(300);
    await axe(s, 'voice-settings');
    await shots(s, SHOTS, 'voice-settings', {
      prepare: async () => {
        await page.waitForSelector('[data-testid="voice-select"] select:not([disabled])', { visible: true });
        await page.mouse.move(5, 5);
        await sleep(250);
      },
    });
    await openTab(s, 'voice', '[data-testid="voice-settings"]');
    await noSidewaysScroll(s, 'voice-settings');
  });

  await s.step('the sample plays with the chosen voice and speed', async () => {
    await openTab(s, 'voice', '[data-testid="voice-select"] select:not([disabled])');
    clearSpoken();
    await page.click('[data-testid="voice-sample"]');
    await waitFor(async () => {
      const a = await audioState(s);
      return a && !a.paused && a.time > 0.1;
    }, { timeout: 20000, what: 'sample playing' });
    const [req] = speechRequests();
    if (req.voice !== 'harbor') throw new Error(`voice ${req.voice}`);
    if ((await audioState(s)).rate !== 1.5) throw new Error(`rate ${(await audioState(s)).rate}`);
    await waitFor(() => page.$eval('[data-testid="voice-sample"]', (e) => /Stop sample/.test(e.textContent)), { what: 'stop label' });
    await page.click('[data-testid="voice-sample"]');
    await waitFor(async () => (await audioState(s)).paused, { what: 'sample stopped' });
  });

  await s.step('replies use the chosen voice and speed; leaving the chat stops reading', async () => {
    const second = await seedChat(base, token, {
      title: 'Two answers',
      question: 'Say something.',
      answer: 'This reply is long enough to be spoken as a single piece of audio by the engine.',
    });
    await load(s, `/c/${second}`, `${sel.ai} [data-testid="read-aloud"]`);
    clearSpoken();
    await page.click(`${sel.ai} [data-testid="read-aloud"]`);
    await page.waitForSelector(`${sel.ai} [data-testid="read-aloud-pause"]`, { visible: true, timeout: 20000 });
    if (speechRequests()[0]?.voice !== 'harbor') throw new Error('the chosen voice was not used');
    if ((await audioState(s)).rate !== 1.5) throw new Error('speed not applied');
    // Leaving the chat stops reading.
    await page.evaluate(() => {
      history.pushState({}, '', '/');
      window.dispatchEvent(new PopStateEvent('popstate'));
    });
    await waitFor(async () => (await audioState(s)).paused, { what: 'stopped on navigation' });
  });

  await s.step('an engine error is shown and the button comes back', async () => {
    s.expectHttp(500, /^\/api\/v1\/audio\/speech$/, 'POST');
    s.expectHttp(502, /^\/api\/v1\/audio\/speech$/, 'POST');
    const cfg = await api(base, token, 'GET', '/api/v1/audio/config');
    await api(base, token, 'POST', '/api/v1/audio/config/update', { ...cfg, tts: { ...cfg.tts, OPENAI_API_BASE_URL: 'http://127.0.0.1:9/v1' } });
    const third = await seedChat(base, token, { title: 'Broken engine', question: 'Hello?', answer: 'An answer nobody will hear today, sadly enough.' });
    await load(s, `/c/${third}`, `${sel.ai} [data-testid="read-aloud"]`);
    await page.click(`${sel.ai} [data-testid="read-aloud"]`);
    await expectToast(s, /Couldn't read this aloud/);
    await page.waitForSelector(`${sel.ai} [data-testid="read-aloud"]`, { visible: true });
  });
} catch (e) {
  err = e;
}
await fake?.close();
await resetAudioEngine(base, token).catch(() => {});
await api(base, token, 'POST', '/api/v1/users/user/settings/update', { ui: { ...(await uiSettings(base, token)), speech: { speed: 1, autoSend: false } } }).catch(() => {});
await finish(s, err);
