// security: uploads and downloads. A user uploads HTML, SVG and script files that try to run on Atrium's origin
// (they would write `atrium.pwned` into localStorage) and a file whose name is a payload. Opening, previewing or
// downloading them never runs them: the server sends them as attachments with nosniff and a sandbox policy, the
// knowledge viewer shows the text the server extracted (never markup), and chat attachments show names as text.
//
//   node e2e/security/5-files.mjs http://127.0.0.1:22610
import { ADMIN, finish, launch, seeder, signOut, sleep, waitFor } from '../lib.mjs';
import { rowAction, seedFile, useMockEmbeddings, waitReady } from '../knowledge/helpers.js';
import { SHOTS, armTraps, assertClean, settle, signInVia, upload } from './lib/sec.mjs';

const BASE = process.argv[2];
const s = await launch(BASE, { tag: 'security-files', out: SHOTS });
const { page } = s;

const HTML = `<!doctype html><title>x</title><script>localStorage.setItem('atrium.pwned','html')</script><img src=x onerror="localStorage.setItem('atrium.pwned','html-img')">`;
const SVG = `<svg xmlns="http://www.w3.org/2000/svg" onload="localStorage.setItem('atrium.pwned','svg')"><script>localStorage.setItem('atrium.pwned','svg-script')</script><rect width="10" height="10"/></svg>`;
const NAME = `<img src=x onerror=__pwn('file-name')>.txt`;

const pwned = () => page.evaluate(() => localStorage.getItem('atrium.pwned'));

const files = {};
let err;
try {
  const seed = await seeder(BASE);
  await seed.shareModels(['mock']);
  await useMockEmbeddings(seed);
  const FAY = await seed.user({ name: 'Fay Files' });

  await s.step('a user uploads HTML, SVG and a file named like a payload', async () => {
    files.html = await upload(seed, FAY, 'page.html', HTML, 'text/html');
    files.svg = await upload(seed, FAY, 'logo.svg', SVG, 'image/svg+xml');
    files.named = await upload(seed, FAY, NAME, 'plain text', 'text/plain');
  });

  await s.step('the server sends them as attachments, with nosniff and a sandbox policy', async () => {
    const token = await seed.tokenOf(FAY);
    for (const [k, f] of Object.entries({ html: files.html, svg: files.svg })) {
      const r = await fetch(`${BASE}/api/v1/files/${f.id}/content`, { headers: { Authorization: `Bearer ${token}` } });
      const cd = r.headers.get('content-disposition') || '';
      if (r.status !== 200 || !/^attachment/.test(cd)) throw new Error(`${k}: ${r.status} ${cd}`);
      if (r.headers.get('x-content-type-options') !== 'nosniff') throw new Error(`${k}: no nosniff`);
      if (!/sandbox/.test(r.headers.get('content-security-policy') || '')) throw new Error(`${k}: no sandbox CSP: ${r.headers.get('content-security-policy')}`);
    }
  });

  await s.step('opening an uploaded HTML or SVG file in a tab never runs it on this origin', async () => {
    await armTraps(page);
    await signInVia(s, '', FAY);
    const probe = await s.browser.newPage();
    const cdp = await probe.createCDPSession();
    await cdp.send('Browser.setDownloadBehavior', { behavior: 'deny' }).catch(() => cdp.send('Page.setDownloadBehavior', { behavior: 'deny' }));
    for (const f of [files.html, files.svg]) {
      await probe.goto(`${BASE}/api/v1/files/${f.id}/content`, { waitUntil: 'load', timeout: 10000 }).catch(() => {});
      await sleep(300);
    }
    await probe.close();
    await page.bringToFront();
    if (await pwned()) throw new Error(`an uploaded file ran on the app's origin: ${await pwned()}`);
  });

  await s.step('chat attachments show names as text; nothing runs', async () => {
    const chat = await seed.call('POST', '/api/v1/chats', { models: ['mock'], title: 'Files' }, FAY);
    const attachments = [files.named, files.html, files.svg].map((f) => ({ type: 'file', fileId: f.id }));
    const sent = await seed.call('POST', `/api/v1/chats/${chat.id}/messages`, { parentId: null, content: 'see attached', models: ['mock'], attachments }, FAY);
    await seed.waitRun(sent.run.id, FAY);
    const chatId = chat.id;
    await s.goto(`/c/${chatId}`, { waitFor: '[data-testid="message-assistant"] [data-testid="message-render"]' });
    await settle(s);
    await assertClean(s, 'attachments');
    if (await pwned()) throw new Error(`ran: ${await pwned()}`);
    const text = await page.evaluate(() => document.body.innerText);
    if (!text.includes(NAME)) throw new Error('the payload file name is not shown as text');
  });

  await s.step('the knowledge viewer shows extracted text; downloads are attachments', async () => {
    // The admin collects untrusted files in a knowledge base.
    const kb = await seed.call('POST', '/api/v1/knowledge-bases', { name: 'Uploads', description: 'Untrusted files' });
    await seedFile(seed, kb.id, 'page.txt', `<p>Visible harbour words</p>${HTML}`);
    await seedFile(seed, kb.id, NAME, 'plain');
    await waitReady(seed, kb.id);
    await signOut(s);
    await signInVia(s, '', ADMIN);
    await s.goto(`/workspace/knowledge/${kb.id}`, { waitFor: '[data-testid="knowledge-file"]' });
    await settle(s);
    await assertClean(s, 'knowledge list');
    await rowAction(s, 'knowledge-file', 'page.txt', 'knowledge-file-view');
    await page.waitForSelector('[data-testid="knowledge-file-viewer"]', { visible: true });
    // The server reads the page's text (it sniffs the HTML): the words are shown, the script is not.
    const shown = await waitFor(async () => {
      const t = await page.$eval('[data-testid="knowledge-file-text"]', (e) => e.textContent).catch(() => '');
      return t.includes('Visible harbour words') ? t : null;
    }, { what: 'the extracted text' });
    if (/localStorage|<script/.test(shown)) throw new Error(`the script came through as text: ${shown.slice(0, 160)}`);
    const href = await page.$eval('[data-testid="knowledge-file-download"]', (a) => a.getAttribute('href') || '');
    if (!/^\/api\/v1\/files\/[^/]+\/content/.test(href)) throw new Error(`download link ${href}`);
    await settle(s);
    await assertClean(s, 'knowledge viewer');
    if (await pwned()) throw new Error(`ran: ${await pwned()}`);
  });
} catch (e) {
  err = e;
}
await finish(s, err);
