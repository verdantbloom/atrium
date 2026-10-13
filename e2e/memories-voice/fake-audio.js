// A fake OpenAI-compatible speech engine for the memories-voice e2e (no dependencies). The Kotlin server's `openai`
// TTS and STT engines are pointed at it, so the browser goes through the real server routes (/api/v1/audio/*).
//
//   import { startFakeAudio } from './fake-audio.js';
//   const fake = await startFakeAudio(21342);   // { url, requests(), clear(), close() }; port 0 picks a free one
//
// Routes (under /v1):
//   POST audio/speech          JSON {input, voice, model} -> a real WAV tone (0.6 s per 10 words, 2.5..6 s), so the
//                              browser can play, pause and stop it; the server transcodes it to MP3.
//   GET  audio/voices          two voices
//   GET  audio/models          one model
//   POST audio/transcriptions  multipart `file` -> {"text": TRANSCRIPT}; records name, type and size of the upload
// (A .js module, so e2e.sh, which runs *.mjs, does not run it as a test.)
import { createServer } from 'node:http';

export const TRANSCRIPT = 'Remind me to water the plants on Friday';
export const VOICES = [
  { id: 'ember', name: 'Ember' },
  { id: 'harbor', name: 'Harbor' },
];

/** `seconds` of a quiet sine tone, 16 kHz mono 16-bit PCM WAV. */
function wav(seconds, freq) {
  const rate = 16000;
  const n = Math.round(seconds * rate);
  const data = Buffer.alloc(n * 2);
  for (let i = 0; i < n; i++) data.writeInt16LE(Math.round(3000 * Math.sin((2 * Math.PI * freq * i) / rate)), i * 2);
  const h = Buffer.alloc(44);
  h.write('RIFF', 0);
  h.writeUInt32LE(36 + data.length, 4);
  h.write('WAVE', 8);
  h.write('fmt ', 12);
  h.writeUInt32LE(16, 16);
  h.writeUInt16LE(1, 20);
  h.writeUInt16LE(1, 22);
  h.writeUInt32LE(rate, 24);
  h.writeUInt32LE(rate * 2, 28);
  h.writeUInt16LE(2, 32);
  h.writeUInt16LE(16, 34);
  h.write('data', 36);
  h.writeUInt32LE(data.length, 40);
  return Buffer.concat([h, data]);
}

const readBody = (req) =>
  new Promise((resolve, reject) => {
    const parts = [];
    req.on('data', (c) => parts.push(c));
    req.on('end', () => resolve(Buffer.concat(parts)));
    req.on('error', reject);
  });

function send(res, status, body, type = 'application/json') {
  const buf = Buffer.isBuffer(body) ? body : Buffer.from(type === 'application/json' ? JSON.stringify(body) : body);
  res.writeHead(status, { 'content-type': type, 'content-length': buf.length });
  res.end(buf);
}

function magic(buf) {
  if (buf.subarray(0, 3).toString('latin1') === 'ID3') return 'ID3';
  if (buf[0] === 0xff && (buf[1] & 0xe0) === 0xe0) return 'MP3';
  if (buf.subarray(0, 4).toString('latin1') === 'RIFF') return 'RIFF';
  if (buf.subarray(0, 4).toString('hex') === '1a45dfa3') return 'WEBM';
  return buf.subarray(0, 4).toString('hex');
}

export async function startFakeAudio(port, host = '127.0.0.1') {
  const log = [];
  const server = createServer(async (req, res) => {
    try {
      const url = new URL(req.url, `http://${host}`);
      const raw = await readBody(req);
      const route = `${req.method} ${url.pathname}`;
      if (route === 'POST /v1/audio/speech') {
        const body = JSON.parse(raw.toString('utf8') || '{}');
        log.push({ route, body });
        const words = String(body.input ?? '').split(/\s+/).filter(Boolean).length;
        const seconds = Math.min(6, Math.max(2.5, words * 0.06));
        return send(res, 200, wav(seconds, body.voice === 'harbor' ? 330 : 440), 'audio/wav');
      }
      if (route === 'GET /v1/audio/voices') return send(res, 200, { voices: VOICES });
      if (route === 'GET /v1/audio/models') return send(res, 200, { models: [{ id: 'fake-tts' }] });
      if (route === 'POST /v1/audio/transcriptions') {
        const form = await new Response(raw, { headers: { 'content-type': req.headers['content-type'] ?? '' } }).formData();
        const file = form.get('file');
        const bytes = file ? Buffer.from(await file.arrayBuffer()) : Buffer.alloc(0);
        log.push({ route, model: form.get('model'), filename: file?.name, type: file?.type, size: bytes.length, magic: magic(bytes) });
        return send(res, 200, { text: ` ${TRANSCRIPT} ` });
      }
      send(res, 404, { detail: 'Not Found' });
    } catch (e) {
      send(res, 500, { detail: String(e) });
    }
  });
  await new Promise((resolve, reject) => {
    server.once('error', reject);
    server.listen(port, host, resolve);
  });
  return {
    url: `http://${host}:${server.address().port}/v1`, // port 0: an ephemeral port
    requests: (route) => log.filter((r) => !route || r.route === route),
    clear: () => log.splice(0),
    close: () => new Promise((resolve) => server.close(resolve)),
  };
}
