// A fake OpenAI-compatible transcription service for the dictation e2e (Node built-ins, loopback). The server's
// `openai` speech-to-text engine is pointed at it, so recordings go through the real `POST /api/v1/audio/transcriptions`.
//
//   const stt = await startFakeStt(port);   // { url, requests, failNext(), close() }
//
// POST /v1/audio/transcriptions (multipart): records the text fields and the file's name, type and size, answers
// {"text": TRANSCRIPT}. (A .js module, so e2e.sh, which runs *.mjs, does not run it as a test.)
import http from 'node:http';

export const TRANSCRIPT = 'Remind me to water the plants on Friday';

/** The parts of a multipart body: `{ name, filename, type, size, value }`. */
function parts(body, boundary) {
  const out = [];
  const sep = Buffer.from(`--${boundary}`);
  let pos = body.indexOf(sep);
  while (pos >= 0) {
    const start = pos + sep.length;
    if (body.subarray(start, start + 2).toString() === '--') break;
    const next = body.indexOf(sep, start);
    if (next < 0) break;
    const part = body.subarray(start + 2, next - 2);
    const headEnd = part.indexOf('\r\n\r\n');
    const head = part.subarray(0, headEnd).toString('utf8');
    const data = part.subarray(headEnd + 4);
    const name = /name="([^"]*)"/.exec(head)?.[1];
    const filename = /filename="([^"]*)"/.exec(head)?.[1] ?? null;
    const type = /content-type:\s*([^\r\n]+)/i.exec(head)?.[1] ?? null;
    out.push({ name, filename, type, size: data.length, value: filename ? null : data.toString('utf8'), head: data.subarray(0, 4).toString('hex') });
    pos = next;
  }
  return out;
}

export async function startFakeStt(port) {
  const requests = [];
  let fail = 0;
  const server = http.createServer((req, res) => {
    const chunks = [];
    req.on('data', (c) => chunks.push(c));
    req.on('end', () => {
      const url = new URL(req.url, `http://127.0.0.1:${port}`);
      if (req.method === 'POST' && url.pathname === '/v1/audio/transcriptions') {
        const boundary = /boundary=([^;]+)/.exec(req.headers['content-type'] || '')?.[1];
        const fields = Object.fromEntries(parts(Buffer.concat(chunks), boundary).map((p) => [p.name, p.filename ? { filename: p.filename, type: p.type, size: p.size, head: p.head } : p.value]));
        requests.push({ auth: req.headers.authorization, fields });
        if (fail > 0) {
          fail--;
          res.writeHead(500, { 'Content-Type': 'application/json' });
          return res.end(JSON.stringify({ error: { message: 'boom' } }));
        }
        res.writeHead(200, { 'Content-Type': 'application/json' });
        return res.end(JSON.stringify({ text: ` ${TRANSCRIPT} ` }));
      }
      res.writeHead(404, { 'Content-Type': 'application/json' });
      res.end('{"error":"not found"}');
    });
  });
  await new Promise((ok, fail2) => server.once('error', fail2).listen(port, '127.0.0.1', ok));
  return {
    url: `http://127.0.0.1:${port}/v1`,
    requests,
    failNext() {
      fail = 1;
    },
    close: () => new Promise((ok) => server.close(ok)),
  };
}

/** In the page: a microphone that hums (an oscillator through Web Audio), so MediaRecorder records real audio. */
export const fakeMicrophone = () => {
  const real = navigator.mediaDevices;
  const getUserMedia = async (constraints) => {
    if (!constraints?.audio) throw new DOMException('no video here', 'NotFoundError');
    const ctx = new AudioContext();
    const osc = ctx.createOscillator();
    const gain = ctx.createGain();
    osc.frequency.value = 220;
    gain.gain.value = 0.3;
    const dest = ctx.createMediaStreamDestination();
    osc.connect(gain).connect(dest);
    osc.start();
    window.__micOpen = (window.__micOpen || 0) + 1;
    return dest.stream;
  };
  Object.defineProperty(navigator, 'mediaDevices', { configurable: true, value: { ...(real ? { enumerateDevices: real.enumerateDevices.bind(real) } : {}), getUserMedia } });
};
