// Helpers shared by the notes e2e files (in a subfolder so e2e.sh doesn't run it as a test).
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { sleep, waitFor } from '../../lib.mjs';

/** The note id of an editor path (`/notes/<id>`). */
export const noteIdFromPath = (p) => p.split('/')[2];

/** The editor's text (CodeMirror lines joined with newlines). */
export const editorText = (page) =>
  page
    .$$eval('[data-testid="notes-editor-content"] .cm-line', (els) =>
      els
        .map((e) => {
          // Other people's carets (with their names) are widgets inside the line: not part of the text.
          const c = e.cloneNode(true);
          c.querySelectorAll('.cm-ySelectionCaret, .cm-widgetBuffer').forEach((w) => w.remove());
          return c.textContent.replace(/⁠/g, '');
        })
        .join('\n'),
    )
    .catch(() => '');

/** Put the caret at the end of the editor's text. */
export async function caretToEnd(page) {
  await page.click('[data-testid="notes-editor-content"]');
  await page.keyboard.down('Control');
  await page.keyboard.press('End');
  await page.keyboard.up('Control');
}

/**
 * Type into the editor at the end of the text (or at the caret with `focus: false`). The text is inserted as typed
 * input (CDP insertText), so Markdown's Enter handling (continuing lists and quotes) doesn't change what lands.
 */
export async function typeInEditor(page, text, { focus = true } = {}) {
  if (focus) await caretToEnd(page);
  for (const chunk of text.match(/.{1,12}/gs) || []) {
    await page.keyboard.sendCharacter(chunk);
    await sleep(15);
  }
}

/** The save indicator's state (`saved`, `saving`, `readonly`, `offline`, `connecting`, `gone`, `failed`). */
export const saveState = (page) => page.$eval('[data-testid="notes-save-state"]', (e) => e.dataset.state).catch(() => null);

/** Wait until the save indicator says `state` (default "Saved"). */
export const waitSaved = (page, timeout = 15000, state = 'saved') =>
  waitFor(async () => (await saveState(page)) === state, { timeout, what: `save state ${state}` });

/** Click a menu item once its menu is open. */
export async function clickMenuItem(page, testId) {
  const item = await page.waitForSelector(`[data-testid="${testId}"]`, { visible: true });
  await sleep(100);
  await item.click();
}

/** Wait until the editor is ready on `page` (the live session joined: "Saved" or "Live (read-only)"). */
export async function editorReady(page) {
  await page.waitForSelector('[data-testid="notes-editor-content"]', { visible: true });
  await waitFor(async () => ['saved', 'readonly'].includes(await saveState(page)), { what: 'note session joined' });
}

/** Open a note's editor (a full page load) and wait for the live session. */
export async function openNote(s, id) {
  await s.goto(`/notes/${id}`, { waitFor: '[data-testid="notes-editor-page"]' });
  await editorReady(s.page);
}

/** Open the composer's "Attach a note" picker (the composer may re-render once the chat page settles: retry). */
export async function openAttachPicker(page) {
  await waitFor(
    async () => {
      if (await page.$('[data-testid="notes-attach-panel"]')) return true;
      await page.click('[data-testid="notes-attach-btn"]');
      await sleep(400);
      return !!(await page.$('[data-testid="notes-attach-panel"]'));
    },
    { timeout: 10000, interval: 200, what: 'attach picker' },
  );
  await page.waitForSelector('#notes-attach-search', { visible: true });
}

/** Wait until the editor's text equals `expected`; the error shows the last text seen. */
export async function waitText(page, expected, what, timeout = 15000) {
  let last = '';
  try {
    await waitFor(
      async () => {
        last = await editorText(page);
        return last === expected;
      },
      { what, timeout },
    );
  } catch {
    throw new Error(`timeout waiting for ${what}: ${JSON.stringify(last)} != ${JSON.stringify(expected)}`);
  }
}

/** Wait until the server's snapshot (`GET /notes/{id}` `content`) equals `expected` (rule 9: about a second). */
export async function waitServerText(seed, id, expected, as, timeout = 15000) {
  let last = null;
  try {
    return await waitFor(
      async () => {
        last = await seed.call('GET', `/api/v1/notes/${id}`, undefined, as);
        return last.content === expected ? last : null;
      },
      { what: 'server snapshot', timeout, interval: 250 },
    );
  } catch {
    throw new Error(`server snapshot of ${id}: ${JSON.stringify(last?.content)} != ${JSON.stringify(expected)}`);
  }
}

/** Frames of a note's topic seen by a page (`s.frames`), optionally only `event` and direction. */
export const noteFrames = (s, id, { event, dir, since = 0 } = {}) =>
  s.frames.filter((f) => f.at >= since && f.topic === `note:${id}` && (!event || f.event === event) && (!dir || f.dir === dir));

/** Make Chrome save downloads of `page` into a fresh directory; returns it. */
export async function downloadsTo(page) {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'atrium-notes-dl-'));
  const cdp = await page.createCDPSession();
  await cdp.send('Browser.setDownloadBehavior', { behavior: 'allow', downloadPath: dir });
  return dir;
}

/** Wait for a finished download in `dir`; returns `{ name, text }`. */
export async function downloaded(dir, timeout = 15000) {
  const name = await waitFor(
    () => fs.readdirSync(dir).find((f) => !f.endsWith('.crdownload')),
    { timeout, what: 'download' },
  );
  await sleep(200);
  return { name, text: fs.readFileSync(path.join(dir, name), 'utf8') };
}

/** Select the editor line that contains `needle` (Home, then Shift+End). */
export async function selectLine(page, needle) {
  const line = await waitFor(
    () =>
      page.evaluateHandle((n) => [...document.querySelectorAll('[data-testid="notes-editor-content"] .cm-line')].find((e) => e.textContent.includes(n)) || null, needle).then((h) =>
        h.asElement(),
      ),
    { what: `line with ${needle}` },
  );
  await line.click();
  await page.keyboard.press('Home');
  await page.keyboard.down('Shift');
  await page.keyboard.press('End');
  await page.keyboard.up('Shift');
}

/** A 2×2 PNG (for uploads). */
export function pngFile() {
  const file = path.join(fs.mkdtempSync(path.join(os.tmpdir(), 'atrium-notes-img-')), 'dot.png');
  const b64 = 'iVBORw0KGgoAAAANSUhEUgAAAAIAAAACCAIAAAD91JpzAAAAFklEQVR4nGNk+M/AwMDAxMDAwMDAAAANHQEDasKb6QAAAABJRU5ErkJggg==';
  fs.writeFileSync(file, Buffer.from(b64, 'base64'));
  return file;
}

/**
 * Wrap the page's WebSocket so a test can take the realtime socket away while HTTP keeps working (a proxy without
 * WebSocket upgrades): `await page.evaluate(() => window.__notesBlockSockets(true))` closes open sockets and makes new
 * ones fail to connect (closed with 1006, no network traffic); `false` lets them through again. Must run before the
 * page loads.
 */
export async function controllableSockets(page) {
  await page.evaluateOnNewDocument(() => {
    const Real = window.WebSocket;
    const open = new Set();
    let blocked = false;
    function refused() {
      const fake = { readyState: 0, protocol: '', onopen: null, onmessage: null, onerror: null, onclose: null, send() {}, close() {} };
      setTimeout(() => {
        fake.readyState = 3;
        if (fake.onerror) fake.onerror({ type: 'error' });
        if (fake.onclose) fake.onclose({ type: 'close', code: 1006, reason: '', wasClean: false });
      }, 30);
      return fake;
    }
    function Wrapped(url, protocols) {
      if (blocked) return refused();
      const ws = new Real(url, protocols);
      open.add(ws);
      ws.addEventListener('close', () => open.delete(ws));
      return ws;
    }
    Wrapped.prototype = Real.prototype;
    for (const k of ['CONNECTING', 'OPEN', 'CLOSING', 'CLOSED']) Wrapped[k] = Real[k];
    window.WebSocket = Wrapped;
    window.__notesBlockSockets = (on) => {
      blocked = on;
      if (on) for (const ws of open) ws.close();
    };
  });
}

/** Empty a text field (select all, delete). */
export async function clearField(page, selector) {
  await page.click(selector);
  await page.keyboard.down('Control');
  await page.keyboard.press('a');
  await page.keyboard.up('Control');
  await page.keyboard.press('Backspace');
}
