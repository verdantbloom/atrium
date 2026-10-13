// security: uploads and downloads. A user uploads HTML, SVG and script files that try to run on Atrium's origin
// (they would write `atrium.pwned` into localStorage) and a file whose name is a payload. Opening, previewing or
// downloading them never runs them: the server sends them as attachments with nosniff, the knowledge viewer shows
// extracted text, chat attachments show names as text, and same-origin HTML URLs are never used as images.
//
//   node atrium/e2e/security/5-files.mjs http://127.0.0.1:21450
import { launch, signOut, finish, apiToken, api, sleep, ADMIN } from '../lib.mjs';
import { seedFile } from '../knowledge/helpers.js';
import { SHOTS, armTraps, assertClean, chatBody, signInVia, upload } from './lib/sec.mjs';

const BASE = process.argv[2];
const s = await launch(BASE, { tag: 'security-files', out: SHOTS });
const { page } = s;
const run = Date.now().toString(36);

const FAY = { name: 'Fay Files', email: `fay-${run}@atrium.test`, password: 'fay-pass-1' };
const HTML = `<!doctype html><title>x</title><script>localStorage.setItem('atrium.pwned','html')</script><img src=x onerror="localStorage.setItem('atrium.pwned','html-img')">`;
const SVG = `<svg xmlns="http://www.w3.org/2000/svg" onload="localStorage.setItem('atrium.pwned','svg')"><script>localStorage.setItem('atrium.pwned','svg-script')</script><rect width="10" height="10"/></svg>`;
const NAME = `<img src=x onerror=__pwn('file-name')>.txt`;

const pwned = () => page.evaluate(() => localStorage.getItem('atrium.pwned'));

let fay;
const files = {};
let err;
try {
  await s.step('a user uploads HTML, SVG and a file named like a payload', async () => {
    const admin = await apiToken(BASE);
    await api(BASE, admin, 'POST', '/api/v1/auths/add', { ...FAY, role: 'user' });
    fay = await apiToken(BASE, FAY);
    files.html = await upload(BASE, fay, 'page.html', HTML, 'text/html');
    files.svg = await upload(BASE, fay, 'logo.svg', SVG, 'image/svg+xml');
    files.named = await upload(BASE, fay, NAME, 'plain text', 'text/plain');
  });

  await s.step('the server sends them as attachments, with nosniff', async () => {
    for (const [k, f] of Object.entries({ html: files.html, svg: files.svg })) {
      const r = await fetch(`${BASE}/api/v1/files/${f.id}/content`, { headers: { Authorization: `Bearer ${fay}` } });
      const cd = r.headers.get('content-disposition') || '';
      if (r.status !== 200 || !/^attachment/.test(cd)) throw new Error(`${k}: ${r.status} ${cd}`);
      if (r.headers.get('x-content-type-options') !== 'nosniff') throw new Error(`${k}: no nosniff`);
    }
    // `/content/html` renders inline only for files an admin owns.
    const r = await fetch(`${BASE}/api/v1/files/${files.html.id}/content/html`, { headers: { Authorization: `Bearer ${fay}` } });
    if (r.status !== 404) throw new Error(`a user's HTML via /content/html: ${r.status}`);
  });

  await s.step('opening an uploaded HTML or SVG file in a tab never runs it on this origin', async () => {
    await armTraps(page);
    await signInVia(s, '', FAY);
    const probe = await s.browser.newPage();
    const cdp = await probe.createCDPSession();
    await cdp.send('Browser.setDownloadBehavior', { behavior: 'deny' }).catch(() => cdp.send('Page.setDownloadBehavior', { behavior: 'deny' }));
    for (const f of [files.html, files.svg]) {
      for (const p of [`/api/v1/files/${f.id}/content`, `/api/v1/files/${f.id}/content/${encodeURIComponent(f.filename || f.meta?.name || 'x')}`]) {
        await probe.goto(BASE + p, { waitUntil: 'load', timeout: 10000 }).catch(() => {});
        await sleep(300);
      }
    }
    await probe.close();
    await page.bringToFront();
    if (await pwned()) throw new Error(`an uploaded file ran on the app's origin: ${await pwned()}`);
  });

  await s.step('chat attachments show names as text; an SVG image is only ever an <img>', async () => {
    const chat = chatBody(
      'Files',
      { content: 'see attached', files: [{ type: 'file', id: files.named.id, name: NAME }, { type: 'file', id: files.html.id, name: 'page.html' }] },
      {
        content: 'Here they are.',
        files: [
          { type: 'image', id: files.svg.id, name: 'logo.svg' },
          { type: 'image', url: `/api/v1/files/${files.html.id}/content/html`, name: 'html as image' },
        ],
      },
    );
    const id = (await api(BASE, fay, 'POST', '/api/v1/chats/new', chat)).id;
    await s.goto(`/c/${id}`, { waitFor: '[data-testid="message-assistant"] [data-testid="message-render"]' });
    await s.idle();
    await sleep(500);
    await assertClean(s, 'attachments');
    if (await pwned()) throw new Error(`ran: ${await pwned()}`);
    const imgs = await page.$$eval('[data-testid="message-assistant"] img', (els) => els.map((e) => e.getAttribute('src')));
    if (imgs.some((src) => /content\/html/.test(src))) throw new Error(`a /content/html URL became an image: ${imgs.join(', ')}`);
    const text = await page.evaluate(() => document.body.innerText);
    if (!text.includes(NAME)) throw new Error('the payload file name is not shown as text');
  });

  await s.step('the knowledge viewer shows extracted text; downloads are attachments', async () => {
    // Knowledge bases are an admin's (users need a workspace permission): the admin collects untrusted files.
    const admin = await apiToken(BASE);
    const kb = await api(BASE, admin, 'POST', '/api/v1/knowledge/create', { name: 'Uploads', description: 'Untrusted files' });
    await seedFile(BASE, admin, kb.id, 'page.txt', HTML);
    await seedFile(BASE, admin, kb.id, NAME, 'plain');
    await signOut(s);
    await signInVia(s, '', ADMIN);
    await s.goto(`/workspace/knowledge/${kb.id}`, { waitFor: '[data-testid="knowledge-file"]' });
    await s.idle();
    await assertClean(s, 'knowledge list');
    const row = await page.$$('[data-testid="knowledge-file"]');
    let opened = false;
    for (const r of row) {
      if ((await r.evaluate((e) => e.textContent)).includes('page.txt')) {
        const menu = await r.$('[data-testid="knowledge-file-menu"]');
        if (menu) {
          await menu.click();
          await page.waitForSelector('[data-testid="knowledge-file-view"]', { visible: true });
          await page.click('[data-testid="knowledge-file-view"]');
        } else {
          await r.click();
        }
        opened = true;
        break;
      }
    }
    if (!opened) throw new Error('page.txt not listed');
    await page.waitForSelector('[data-testid="knowledge-file-viewer"]', { visible: true });
    await page.waitForSelector('[data-testid="knowledge-file-text"]', { visible: true, timeout: 15000 });
    await sleep(300);
    const shown = await page.$eval('[data-testid="knowledge-file-text"]', (e) => e.textContent);
    if (!shown.includes("localStorage.setItem('atrium.pwned','html')")) throw new Error(`the viewer should show the source as text: ${shown.slice(0, 120)}`);
    const href = await page.$eval('[data-testid="knowledge-file-download"]', (a) => a.getAttribute('href'));
    if (!/attachment=true/.test(href)) throw new Error(`download link ${href}`);
    await assertClean(s, 'knowledge viewer');
    if (await pwned()) throw new Error(`ran: ${await pwned()}`);
    await signOut(s).catch(() => {});
  });
} catch (e) {
  err = e;
}
await finish(s, err);
