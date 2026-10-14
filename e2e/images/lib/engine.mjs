// A small fake OpenAI-compatible image engine for the images suite, run inside the test process on an ephemeral
// loopback port (no fixed port, nothing left running after the test). atrium-server reaches it as the admin-set
// engine of `images.generation.openai` / `images.edit.openai` (features/images.md rule 7: loopback is allowed).
//
//   POST /v1/images/generations   JSON {model, prompt, n, size, response_format}  -> {created, data: [{b64_json}]}
//   POST /v1/images/edits         multipart (model, prompt, n, size, image / image[] parts, mask) -> same answer
//
// The prompt steers the answer, so tests can cause each outcome on purpose:
//   "[hold]"     waits until `engine.release()` (a job that stays running; the next one queues behind it)
//   "[fail]"     answers 500 {error: {message: "The fake engine broke on purpose"}}  -> job failed, upstream_error
//   "[empty]"    answers 200 {data: []}                                               -> job failed, images.empty_result
//   "[revise]"   adds `revised_prompt` to every image (the engine's own revision)
// Every request is recorded in `engine.requests` ({path, contentType, json?, fields?, imageParts}).
import http from 'node:http';
import zlib from 'node:zlib';

/** A `w`×`h` PNG of one colour (RGB, 8 bit): a real, decodable image. */
export function png(w = 64, h = 64, [r, g, b] = [70, 199, 220]) {
  const chunk = (type, data) => {
    const len = Buffer.alloc(4);
    len.writeUInt32BE(data.length);
    const body = Buffer.concat([Buffer.from(type, 'latin1'), data]);
    const crc = Buffer.alloc(4);
    crc.writeUInt32BE(zlib.crc32(body) >>> 0);
    return Buffer.concat([len, body, crc]);
  };
  const ihdr = Buffer.alloc(13);
  ihdr.writeUInt32BE(w, 0);
  ihdr.writeUInt32BE(h, 4);
  ihdr[8] = 8; // bit depth
  ihdr[9] = 2; // RGB
  const row = Buffer.concat([Buffer.from([0]), Buffer.from(Array.from({ length: w }, () => [r, g, b]).flat())]);
  const raw = Buffer.concat(Array.from({ length: h }, () => row));
  return Buffer.concat([Buffer.from([137, 80, 78, 71, 13, 10, 26, 10]), chunk('IHDR', ihdr), chunk('IDAT', zlib.deflateSync(raw)), chunk('IEND', Buffer.alloc(0))]);
}

/** A colour from the prompt, so different prompts give visibly different pictures. */
function colourOf(text, i) {
  let h = 2166136261;
  for (const c of `${text}#${i}`) h = Math.imul(h ^ c.charCodeAt(0), 16777619) >>> 0;
  return [60 + (h & 0x7f), 90 + ((h >> 8) & 0x7f), 110 + ((h >> 16) & 0x7f)];
}

/** The fields and file parts of a multipart body (enough for the server's edit requests). */
function parseMultipart(body, contentType) {
  const m = /boundary=(?:"([^"]+)"|([^;]+))/i.exec(contentType || '');
  if (!m) return { fields: {}, files: [] };
  const boundary = Buffer.from(`--${m[1] || m[2]}`);
  const fields = {};
  const files = [];
  let pos = body.indexOf(boundary);
  while (pos >= 0) {
    const start = pos + boundary.length;
    if (body.subarray(start, start + 2).toString() === '--') break;
    const next = body.indexOf(boundary, start);
    if (next < 0) break;
    const part = body.subarray(start + 2, next - 2); // skip CRLF after the boundary and before the next one
    const split = part.indexOf('\r\n\r\n');
    const head = part.subarray(0, split).toString('utf8');
    const content = part.subarray(split + 4);
    const name = /name="([^"]*)"/i.exec(head)?.[1];
    const fileName = /filename="([^"]*)"/i.exec(head)?.[1];
    if (fileName !== undefined) files.push({ name, fileName, size: content.length, png: content.subarray(1, 4).toString('latin1') === 'PNG' });
    else if (name) fields[name] = content.toString('utf8');
    pos = next;
  }
  return { fields, files };
}

/** Start the engine; resolves with `{ url, baseUrl, requests, release(), close() }`. */
export async function startEngine() {
  const requests = [];
  let holds = [];
  const server = http.createServer((req, res) => {
    const chunks = [];
    req.on('data', (c) => chunks.push(c));
    req.on('end', async () => {
      const body = Buffer.concat(chunks);
      const contentType = req.headers['content-type'] || '';
      const entry = { method: req.method, path: req.url, contentType, auth: req.headers.authorization || null, at: Date.now() };
      let prompt = '';
      let n = 1;
      if (req.url.endsWith('/images/generations')) {
        try {
          entry.json = JSON.parse(body.toString('utf8'));
        } catch {
          entry.json = null;
        }
        prompt = entry.json?.prompt || '';
        n = Number(entry.json?.n || 1);
      } else if (req.url.endsWith('/images/edits')) {
        const { fields, files } = parseMultipart(body, contentType);
        entry.fields = fields;
        entry.imageParts = files.filter((f) => f.name === 'image' || f.name === 'image[]');
        prompt = fields.prompt || '';
        n = Number(fields.n || 1);
      } else {
        res.writeHead(404, { 'Content-Type': 'application/json' });
        res.end(JSON.stringify({ error: { message: 'not found' } }));
        return;
      }
      requests.push(entry);
      if (prompt.includes('[hold]')) await new Promise((resolve) => holds.push(resolve));
      if (prompt.includes('[fail]')) {
        res.writeHead(500, { 'Content-Type': 'application/json' });
        res.end(JSON.stringify({ error: { message: 'The fake engine broke on purpose' } }));
        return;
      }
      const data = prompt.includes('[empty]')
        ? []
        : Array.from({ length: Math.max(1, Math.min(4, n)) }, (_, i) => ({
            b64_json: png(64, 64, colourOf(prompt, i)).toString('base64'),
            ...(prompt.includes('[revise]') ? { revised_prompt: `Revised: ${prompt.replace('[revise]', '').trim()}` } : {}),
          }));
      res.writeHead(200, { 'Content-Type': 'application/json' });
      res.end(JSON.stringify({ created: Math.floor(Date.now() / 1000), data }));
    });
  });
  await new Promise((resolve) => server.listen(0, '127.0.0.1', resolve));
  const url = `http://127.0.0.1:${server.address().port}`;
  return {
    url,
    baseUrl: `${url}/v1`,
    requests,
    /** Let every held request answer. */
    release() {
      const h = holds;
      holds = [];
      for (const r of h) r();
    },
    get held() {
      return holds.length;
    },
    async close() {
      this.release();
      server.closeAllConnections?.();
      await new Promise((resolve) => server.close(() => resolve()));
    },
  };
}

/**
 * Point the server's `images` settings at the engine as the admin (merge patch, features/images.md §Settings):
 * generation and editing through engine `openai`. `generation`/`edit` false switch a feature off.
 */
export async function enableImages(seed, engine, { generation = true, edit = true, size = '512x512', maxConcurrentJobsPerUser, timeoutSeconds } = {}) {
  const openai = { baseUrl: engine.baseUrl, apiKey: 'sk-fake-engine' };
  return seed.settings('images', {
    generation: { enabled: generation, engine: 'openai', model: 'dall-e-2', size, openai },
    edit: { enabled: edit, engine: 'openai', openai },
    ...(maxConcurrentJobsPerUser ? { maxConcurrentJobsPerUser } : {}),
    ...(timeoutSeconds ? { timeoutSeconds } : {}),
  });
}
