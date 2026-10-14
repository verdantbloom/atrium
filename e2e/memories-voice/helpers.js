// Shared steps for the memories-voice e2e files (a .js module: e2e.sh runs only *.mjs).
import { waitFor } from '../lib.mjs';

/** Record the JSON bodies of `POST /api/v1/audio/<path>` requests the page sends. */
export function recordAudio(page) {
  const sent = [];
  page.on('request', (r) => {
    const m = /\/api\/v1\/audio\/(speech|voices\/preview|transcriptions)$/.exec(new URL(r.url()).pathname);
    if (!m || r.method() !== 'POST') return;
    let body = null;
    try {
      body = m[1] === 'transcriptions' ? r.postData() : JSON.parse(r.postData() || 'null');
    } catch {}
    sent.push({ kind: m[1], body, at: Date.now() });
  });
  return sent;
}

/** Wait for the next request of `kind` after `since` entries; returns it. */
export const nextAudio = (sent, kind, since = 0, timeout = 20000) =>
  waitFor(() => sent.slice(since).find((x) => x.kind === kind), { what: `POST /audio/${kind}`, timeout });

/** The status of read-aloud under the reply `n` (0-based): idle, loading, playing, paused. */
export async function readState(page, n = 0) {
  return page.evaluate((i) => {
    const row = document.querySelectorAll('[data-testid="message-assistant"]')[i];
    if (!row) return 'none';
    if (row.querySelector('[data-testid="read-aloud-loading"]')) return 'loading';
    if (row.querySelector('[data-testid="read-aloud-pause"]')) return 'playing';
    if (row.querySelector('[data-testid="read-aloud-resume"]')) return 'paused';
    if (row.querySelector('[data-testid="read-aloud"]')) return 'idle';
    return 'none';
  }, n);
}

/** Click a read-aloud control under reply `n`. */
export const readClick = (page, testId, n = 0) =>
  page.evaluate((id, i) => document.querySelectorAll('[data-testid="message-assistant"]')[i].querySelector(`[data-testid="${id}"]`).click(), testId, n);

/** A stand-in for the browser's speech synthesis (headless Chrome has no voices): records what it was asked to say. */
export const fakeSpeechSynthesis = () => {
  window.__spoken = [];
  const synth = {
    speaking: false,
    paused: false,
    getVoices: () => [
      { voiceURI: 'Test Voice EN', name: 'Test Voice EN', lang: 'en-US', localService: true, default: true },
      { voiceURI: 'Test Voix FR', name: 'Test Voix FR', lang: 'fr-FR', localService: true, default: false },
    ],
    addEventListener() {},
    speak(u) {
      window.__spoken.push({ text: u.text, rate: u.rate, volume: u.volume, voice: u.voice?.name || null, lang: u.lang || null });
      synth.speaking = true;
      setTimeout(() => u.onstart && u.onstart({}), 50);
      setTimeout(() => {
        synth.speaking = false;
        if (u.onend) u.onend({});
      }, 1200);
    },
    cancel() {
      synth.speaking = false;
    },
    pause() {
      synth.paused = true;
    },
    resume() {
      synth.paused = false;
    },
  };
  Object.defineProperty(window, 'speechSynthesis', { value: synth, configurable: true });
  window.SpeechSynthesisUtterance = function SpeechSynthesisUtterance(text) {
    this.text = text;
  };
};
