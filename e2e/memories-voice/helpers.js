// Shared steps for the memories-voice e2e files (a .js module, so e2e.sh, which runs *.mjs, does not run it as a test).
import { randomUUID } from 'node:crypto';
import { api, sleep, waitFor } from '../lib.mjs';
import { startFakeAudio } from './fake-audio.js';

export const SHOTS = process.env.ATRIUM_SHOTS || new URL('../../../reports/atrium-memories-voice', import.meta.url).pathname;

export const sel = {
  input: '#composer-input',
  send: '[data-testid="composer-send"]',
  user: '[data-testid="message-user"]',
  ai: '[data-testid="message-assistant"]',
};

/** The page's visible text matches `re` (waits). */
export async function expectText(s, re, timeout = 15000) {
  await waitFor(async () => re.test(await s.page.evaluate(() => document.body.innerText)), { timeout, what: `text ${re}` });
}

/** A toast whose text matches `re` appears. */
export async function expectToast(s, re, timeout = 15000) {
  await waitFor(() => s.page.$$eval('.ui-toast', (els, src) => els.some((e) => new RegExp(src).test(e.innerText)), re.source), {
    timeout,
    what: `toast ${re}`,
  });
}

/** Load `p` with a full page load and wait for `waitSel`. */
export async function load(s, p, waitSel) {
  await s.goto('/');
  await s.goto(p);
  await s.navigating(() => s.page.reload({ waitUntil: 'domcontentloaded' }));
  if (waitSel) await s.page.waitForSelector(waitSel, { visible: true });
  await s.idle(300);
}

/** Open the settings dialog on a tab (by its hash link) after a fresh load. */
export async function openTab(s, tab, waitSel) {
  await load(s, `/#settings/${tab}`, `[data-testid="settings-panel-${tab}"]`);
  if (waitSel) await s.page.waitForSelector(waitSel, { visible: true });
  await sleep(250); // the dialog fades in
}

/** Activate a control from the keyboard (focus + Enter). */
export async function press(s, selector) {
  await s.page.waitForSelector(`${selector}:not([disabled])`, { visible: true });
  await s.page.focus(selector);
  await s.page.keyboard.press('Enter');
}

/** Replace an input's text. */
export async function fill(s, selector, text) {
  await s.page.click(selector, { clickCount: 3 });
  await s.page.keyboard.down('Control');
  await s.page.keyboard.press('a');
  await s.page.keyboard.up('Control');
  await s.page.keyboard.press('Backspace');
  if (text) await s.page.type(selector, text);
}

export const toggleState = (s, label) =>
  s.page.$eval(`button[role="switch"][aria-label="${label}"]`, (e) => ({ on: e.getAttribute('aria-checked') === 'true', disabled: e.getAttribute('aria-disabled') === 'true' }));

/** Pick an option of the native select inside the element with data-testid `testId`. */
export async function choose(s, testId, value) {
  const select = `[data-testid="${testId}"] select`;
  await s.page.waitForSelector(`${select}:not([disabled])`, { visible: true });
  await s.page.select(select, value);
}

/** The signed-in user's `ui` settings, from the API. */
export async function uiSettings(base, token) {
  return (await api(base, token, 'GET', '/api/v1/users/user/settings'))?.ui ?? {};
}

/** A regular user (created by the admin); returns its credentials. */
export async function makeUser(base, adminToken, name) {
  const user = { name, email: `${name.toLowerCase()}-${Date.now()}@atrium.test`, password: `${name.toLowerCase()}-pass-1` };
  await api(base, adminToken, 'POST', '/api/v1/auths/add', { ...user, role: 'user' });
  return user;
}

/** A chat with one question and the given answer, created through the API; returns its id. */
export async function seedChat(base, token, { title, question, answer, model = 'mock' }) {
  const u = randomUUID();
  const a = randomUUID();
  const t0 = Math.floor(Date.now() / 1000) - 60;
  const messages = {
    [u]: { id: u, parentId: null, childrenIds: [a], role: 'user', content: question, timestamp: t0, models: [model] },
    [a]: { id: a, parentId: u, childrenIds: [], role: 'assistant', content: answer, model, done: true, timestamp: t0 + 1 },
  };
  const chat = await api(base, token, 'POST', '/api/v1/chats/new', {
    chat: { title, models: [model], history: { currentId: a, messages }, messages: [], tags: [], files: [], timestamp: Date.now() },
  });
  return chat.id;
}

/** The fake speech engine on the port after the mock LLM's, wired in as the server's TTS and STT engine. */
export async function useFakeAudio(base, adminToken) {
  const port = Number(new URL(base).port) + 2;
  const fake = await startFakeAudio(port);
  await setAudioEngine(base, adminToken, fake.url);
  return fake;
}

/** Point the server's OpenAI-compatible TTS and STT engines at `url`. */
export async function setAudioEngine(base, adminToken, url) {
  const cfg = await api(base, adminToken, 'GET', '/api/v1/audio/config');
  cfg.tts = { ...cfg.tts, ENGINE: 'openai', OPENAI_API_BASE_URL: url, OPENAI_API_KEY: 'fake-key', MODEL: 'fake-tts', VOICE: 'ember', SPLIT_ON: 'punctuation' };
  cfg.stt = { ...cfg.stt, ENGINE: 'openai', OPENAI_API_BASE_URL: url, OPENAI_API_KEY: 'fake-key', MODEL: 'fake-stt' };
  await api(base, adminToken, 'POST', '/api/v1/audio/config/update', cfg);
}

/** Put the engines back to the server defaults (other suites run on the same database). */
export async function resetAudioEngine(base, adminToken) {
  const cfg = await api(base, adminToken, 'GET', '/api/v1/audio/config');
  cfg.tts = { ...cfg.tts, ENGINE: '', OPENAI_API_BASE_URL: 'https://api.openai.com/v1', OPENAI_API_KEY: '', MODEL: 'tts-1', VOICE: 'alloy' };
  cfg.stt = { ...cfg.stt, ENGINE: '', OPENAI_API_BASE_URL: 'https://api.openai.com/v1', OPENAI_API_KEY: '', MODEL: '' };
  await api(base, adminToken, 'POST', '/api/v1/audio/config/update', cfg);
}

/**
 * Test instrumentation, installed before the app loads:
 * - a microphone: `getUserMedia` answers with a 300 Hz tone from Web Audio (headless Chrome has no input device),
 *   or rejects as the browser does when the user blocks the microphone (`window.__micMode = 'deny'`);
 * - `window.__audio`: the last media element that played (read-aloud uses detached `Audio` objects).
 */
export async function instrument(s) {
  await s.page.evaluateOnNewDocument(() => {
    window.__mic = { calls: 0, live: 0 };
    navigator.mediaDevices.getUserMedia = async () => {
      window.__mic.calls++;
      if (window.__micMode === 'deny') throw new DOMException('Permission denied', 'NotAllowedError');
      const ctx = new AudioContext();
      await ctx.resume();
      const osc = ctx.createOscillator();
      const gain = ctx.createGain();
      osc.frequency.value = 300;
      gain.gain.value = 0.2;
      const dest = ctx.createMediaStreamDestination();
      osc.connect(gain).connect(dest);
      osc.start();
      for (const track of dest.stream.getTracks()) {
        window.__mic.live++;
        const stop = track.stop.bind(track);
        track.stop = () => {
          window.__mic.live--;
          stop();
          osc.stop();
          ctx.close();
        };
      }
      return dest.stream;
    };
    const play = HTMLMediaElement.prototype.play;
    HTMLMediaElement.prototype.play = function () {
      window.__audio = this;
      window.__plays = (window.__plays || 0) + 1;
      return play.call(this);
    };
  });
}

/** State of the last played audio element. */
export const audioState = (s) =>
  s.page.evaluate(() => {
    const a = window.__audio;
    return a ? { paused: a.paused, time: a.currentTime, rate: a.playbackRate, src: !!a.getAttribute('src'), plays: window.__plays } : null;
  });

export { sleep };
