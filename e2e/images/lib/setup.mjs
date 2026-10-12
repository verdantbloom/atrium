// Shared setup of the images suite: the harness's fake image services and the server's image settings.
//
// The fake (harness/fakes/images/server.mjs) plays OpenAI's image API on one of our ports (the backend's + 3): JSON
// generations and multipart edits answer with small PNGs; a prompt containing `fail400` answers 400.
import { spawn } from 'node:child_process';
import fs from 'node:fs';
import path from 'node:path';
import zlib from 'node:zlib';
import { fileURLToPath } from 'node:url';
import { DESKTOP, api, sleep } from '../../lib.mjs';

const HERE = path.dirname(fileURLToPath(import.meta.url));
export const REPO = path.resolve(HERE, '../../../..');
export const SHOTS = process.env.ATRIUM_SHOTS || path.join(REPO, 'reports/atrium-images');

/** Start the fake image service on `base`'s port + 3; resolves once it answers. Returns its URL and a stop function. */
export async function startFake(base) {
  const port = Number(new URL(base).port) + 3;
  const child = spawn(process.execPath, [path.join(REPO, 'harness/fakes/images/server.mjs'), String(port)], { stdio: 'ignore' });
  const stop = () => {
    try {
      child.kill();
    } catch {}
  };
  process.on('exit', stop);
  const url = `http://127.0.0.1:${port}`;
  for (let i = 0; i < 50; i++) {
    try {
      const r = await fetch(`${url}/_reset`);
      if (r.ok) return { url, stop };
    } catch {}
    await sleep(100);
  }
  stop();
  throw new Error(`the fake image service did not start on ${port}`);
}

/** Point the server's image settings at the fake (generation and editing through the OpenAI engine). */
export async function enableImages(base, token, fakeUrl, { generation = true, edit = true } = {}) {
  const cfg = await api(base, token, 'GET', '/api/v1/images/config');
  const next = {
    ...cfg,
    ENABLE_IMAGE_GENERATION: generation,
    IMAGE_GENERATION_ENGINE: 'openai',
    IMAGE_GENERATION_MODEL: 'dall-e-2',
    IMAGE_SIZE: '512x512',
    IMAGES_OPENAI_API_BASE_URL: `${fakeUrl}/openai/v1`,
    IMAGES_OPENAI_API_KEY: 'sk-atrium',
    ENABLE_IMAGE_EDIT: edit,
    IMAGE_EDIT_ENGINE: 'openai',
    IMAGE_EDIT_MODEL: 'gpt-image-1',
    IMAGES_EDIT_OPENAI_API_BASE_URL: `${fakeUrl}/openai/v1`,
    IMAGES_EDIT_OPENAI_API_KEY: 'sk-atrium',
  };
  await api(base, token, 'POST', '/api/v1/images/config/update', next);
  return cfg;
}

/** Switch image creation and editing off again (the suites after this one share the database). */
export async function disableImages(base, token) {
  const cfg = await api(base, token, 'GET', '/api/v1/images/config');
  await api(base, token, 'POST', '/api/v1/images/config/update', { ...cfg, ENABLE_IMAGE_GENERATION: false, ENABLE_IMAGE_EDIT: false });
}

/**
 * Screenshots at 1440×900 and 390×844 without mobile emulation (that reloads the page and would lose open dialogs and
 * results). The layout follows the width (phones are <= 760 px).
 */
export async function shots(s, name, { prepare } = {}) {
  fs.mkdirSync(SHOTS, { recursive: true });
  for (const [label, vp] of [['1440', DESKTOP], ['390', { width: 390, height: 844, deviceScaleFactor: 2 }]]) {
    await s.page.setViewport(vp);
    await sleep(300);
    if (prepare) await prepare(label);
    await sleep(250);
    await s.page.screenshot({ path: path.join(SHOTS, `${name}-${label}.png`) });
  }
  await s.page.setViewport(DESKTOP);
  await sleep(200);
}

/** Every `<img>` matching `sel` has loaded real pixels. */
export const imagesLoaded = (page, sel) =>
  page.$$eval(sel, (els) => els.length > 0 && els.every((img) => img.complete && img.naturalWidth > 0));

/** A `w`×`h` PNG of one colour (for uploads). */
export function png(w = 48, h = 32, [r, g, b] = [70, 199, 220]) {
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
  return Buffer.concat([
    Buffer.from([137, 80, 78, 71, 13, 10, 26, 10]),
    chunk('IHDR', ihdr),
    chunk('IDAT', zlib.deflateSync(raw)),
    chunk('IEND', Buffer.alloc(0)),
  ]);
}
