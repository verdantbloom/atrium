// Shared steps for the settings-account and memories-voice e2e files (a .js module: e2e.sh runs only *.mjs).
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import zlib from 'node:zlib';
import { sleep } from '../lib.mjs';

/** Open the settings dialog on `tab` after a full page load (the `#settings/<tab>` link). */
export async function openTab(s, tab, waitSel) {
  // Only the hash would change from the same URL (no reload): load the page for real.
  await s.goto(`/#settings/${tab}`);
  await s.navigating(() => s.page.reload({ waitUntil: 'domcontentloaded' }));
  await s.page.waitForSelector(`[data-testid="settings-panel-${tab}"]`, { visible: true });
  if (waitSel) await s.page.waitForSelector(waitSel, { visible: true });
  await s.idle(300);
  await sleep(200); // the dialog fades in
}

/** Click the confirm button of the open ConfirmDialog. */
export async function confirm(s) {
  await s.page.waitForSelector('[data-testid="confirm-dialog-confirm"]', { visible: true });
  await s.page.click('[data-testid="confirm-dialog-confirm"]');
}

/** A real PNG file of `w`×`h` pixels (a gradient), written to a temporary file; returns its path. */
export function pngFile(w, h, name = 'picture.png') {
  const crcTable = Array.from({ length: 256 }, (_, n) => {
    let c = n;
    for (let k = 0; k < 8; k++) c = c & 1 ? 0xedb88320 ^ (c >>> 1) : c >>> 1;
    return c >>> 0;
  });
  const crc = (buf) => {
    let c = 0xffffffff;
    for (const b of buf) c = crcTable[(c ^ b) & 0xff] ^ (c >>> 8);
    return (c ^ 0xffffffff) >>> 0;
  };
  const chunk = (type, data) => {
    const len = Buffer.alloc(4);
    len.writeUInt32BE(data.length);
    const td = Buffer.concat([Buffer.from(type), data]);
    const c = Buffer.alloc(4);
    c.writeUInt32BE(crc(td));
    return Buffer.concat([len, td, c]);
  };
  const ihdr = Buffer.alloc(13);
  ihdr.writeUInt32BE(w, 0);
  ihdr.writeUInt32BE(h, 4);
  ihdr[8] = 8;
  ihdr[9] = 2; // RGB
  const rows = [];
  for (let y = 0; y < h; y++) {
    const row = Buffer.alloc(1 + w * 3);
    for (let x = 0; x < w; x++) {
      row[1 + x * 3] = (x * 255) / w;
      row[2 + x * 3] = 120;
      row[3 + x * 3] = (y * 255) / h;
    }
    rows.push(row);
  }
  const png = Buffer.concat([
    Buffer.from([0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a]),
    chunk('IHDR', ihdr),
    chunk('IDAT', zlib.deflateSync(Buffer.concat(rows))),
    chunk('IEND', Buffer.alloc(0)),
  ]);
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'atrium-png-'));
  const file = path.join(dir, name);
  fs.writeFileSync(file, png);
  return file;
}

/** Write `text` to a temporary file named `name`; returns its path. */
export function textFile(name, text) {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'atrium-file-'));
  const file = path.join(dir, name);
  fs.writeFileSync(file, text);
  return file;
}
