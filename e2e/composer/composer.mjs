// Composer e2e: the centred and docked composer against atrium-server and the mock LLM. Multiline input and
// Enter/Shift+Enter (and "send with Enter" off), the model picker (search, recent, compare, default models in
// /me/settings), `/` prompts with variables, attachments (button with upload progress and the server reading the file,
// paste, drop, a failed upload tried again, the server's file limits), `#` knowledge bases, earlier files and web pages,
// a web page sent and read by the server's page loader, "Run code" and tools, what a send carries (SendMessageRequest), stop while a reply is written, "Search the web" once
// the server offers it, and a user without the rights.
//
//   scripts/backend.sh 22420 start && node e2e/composer/composer.mjs http://127.0.0.1:22420
import fs from 'node:fs';
import http from 'node:http';
import os from 'node:os';
import path from 'node:path';
import { DESKTOP, axe, finish, launch, noSidewaysScroll, pathOf, seeder, signIn, signOut, sleep, waitFor, waitPath } from '../lib.mjs';
import { SHOTS, stampOffice } from '../chat-thread/lib/thread.mjs';

const base = process.argv[2];
const PORT = Number(new URL(base).port) + 2;
const s = await launch(base, { tag: 'composer', out: SHOTS });
const { page } = s;
const INPUT = '#composer-input';

const tmp = fs.mkdtempSync(path.join(os.tmpdir(), 'atrium-composer-'));
const file = (name, content) => {
  const p = path.join(tmp, name);
  fs.writeFileSync(p, content);
  return p;
};
// A 1×1 PNG.
const PNG = Buffer.from('iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg==', 'base64');

// Screenshots at 1440×900 and 390×844 without switching the page to mobile emulation (that reloads the page and would
// lose the draft, open lists and attachments). Layout follows the width (phones are <= 760 px).
async function shots(name, { prepare } = {}) {
  fs.mkdirSync(SHOTS, { recursive: true });
  for (const [label, vp] of [['1440', DESKTOP], ['390', { width: 390, height: 844, deviceScaleFactor: 2 }]]) {
    await page.setViewport(vp);
    await sleep(250);
    if (prepare) await prepare(label);
    await sleep(200);
    await page.screenshot({ path: path.join(SHOTS, `${name}-${label}.png`) });
  }
  await page.setViewport(DESKTOP);
  await sleep(200);
}

const value = () => page.$eval(INPUT, (el) => el.value);
const count = (sel) => page.$$eval(sel, (els) => els.length);
const attr = (sel, name) => page.$eval(sel, (el, n) => el.getAttribute(n), name);
async function clearInput() {
  await page.click(INPUT);
  await page.keyboard.down('Control');
  await page.keyboard.press('KeyA');
  await page.keyboard.up('Control');
  await page.keyboard.press('Backspace');
  await waitFor(async () => (await value()) === '', { what: 'an empty composer' });
}
async function typeIn(text) {
  await page.click(INPUT);
  await page.keyboard.type(text);
}
const streamingDone = () =>
  waitFor(async () => (await count('[data-testid="composer-stop"]')) === 0 && (await count('[data-testid="composer-send"]')) === 1, {
    timeout: 40000,
    what: 'the reply to finish',
  });
async function openPicker() {
  await page.click('[data-testid="model-picker"]');
  await page.waitForSelector('[data-testid="model-panel"]', { visible: true });
  await waitFor(() => page.evaluate(() => document.activeElement?.id === 'composer-models-q'), { what: 'focus in the model search' });
}
async function closePopover() {
  await page.keyboard.press('Escape');
  await waitFor(async () => (await count('.ui-popover')) === 0, { what: 'the popover to close' });
}
const rows = () => page.$$eval('[data-testid="composer-suggest-row"]', (els) => els.map((e) => e.innerText).join('|'));
// Every status an attachment shows on its way (uploading, reading, ready, failed), by file name.
const seenStatuses = () => page.evaluate(() => window.__seen || {});

// The send requests the page makes (to check what the composer put in them).
const sends = [];
const creates = [];
page.on('request', (r) => {
  const p = new URL(r.url()).pathname;
  if (r.method() !== 'POST') return;
  try {
    if (/^\/api\/v1\/chats\/[^/]+\/messages$/.test(p)) sends.push(JSON.parse(r.postData() || '{}'));
    if (p === '/api/v1/chats') creates.push(JSON.parse(r.postData() || '{}'));
  } catch {}
});

// The server's page loader for the web page step: a Firecrawl-style service on 127.0.0.1 (an admin-set target may be
// local; the page's own address is a public IP literal that the server checks but never contacts, so nothing leaves
// the machine).
const scrapes = [];
const loader = http.createServer((req, res) => {
  let body = '';
  req.on('data', (c) => (body += c));
  req.on('end', () => {
    if (req.method !== 'POST' || req.url !== '/v1/scrape') {
      res.writeHead(404).end();
      return;
    }
    const { url } = JSON.parse(body || '{}');
    scrapes.push({ url, auth: req.headers.authorization });
    const out = JSON.stringify({ success: true, data: { markdown: '# Kiwi harvest report\n\nThe kiwi harvest was early this year.', metadata: { title: 'Kiwi harvest report', sourceURL: url } } });
    res.writeHead(200, { 'content-type': 'application/json' }).end(out);
  });
});
await new Promise((r) => loader.listen(0, '127.0.0.1', r));
const PAGE_URL = 'https://93.184.215.14/kiwi-report';

let office;
try {
  const seed = await seeder(base);
  await seed.settings('tasks', { tagsEnabled: false, followUpsEnabled: false });
  await seed.settings('code', { interpreter: { enabled: true } });
  office = await stampOffice(seed, { port: PORT, confirm: false });
  const everyone = { everyone: 'read', grants: [] };
  await seed.call('POST', '/api/v1/prompts', { command: 'greet', name: 'Greeting', content: 'Say hello to {{USER_NAME}} about {{topic}}', access: everyone });
  await seed.call('POST', '/api/v1/prompts', { command: 'brief', name: 'Briefing', content: 'Brief me on {{CURRENT_DATE}}', access: everyone });
  const kb = await seed.call('POST', '/api/v1/knowledge-bases', { name: 'Handbook', description: 'Team handbook', access: everyone });
  // Robin may not attach, compare or run code, and has no model yet.
  await seed.call('PATCH', '/api/v1/permissions/defaults', {
    permissions: { 'chat.file_upload': false, 'chat.web_pages': false, 'chat.multiple_models': false, 'features.code_interpreter': false },
  });
  const robin = await seed.user({ name: 'Robin Plain' });
  const admins = await seed.group({
    name: 'Composer power users',
    permissions: { 'chat.file_upload': true, 'chat.web_pages': true, 'chat.multiple_models': true, 'features.code_interpreter': true },
  });
  await seed.settings('web-loader', { engine: 'firecrawl', firecrawl: { apiUrl: `http://127.0.0.1:${loader.address().port}`, apiKey: 'fc-local-key' } });
  const ann = await seed.user({ name: 'Ann Writer' });
  await seed.addToGroup(admins.id, ann.id);
  // Base models are shared with Ann's group only (Robin gets one later).
  const groupOnly = { access: { everyone: 'none', grants: [{ principalType: 'group', principalId: admins.id, level: 'read' }] } };
  for (const id of ['mock', 'mock-reasoner', 'mock-tools']) await seed.call('PATCH', `/api/v1/models/${id}`, groupOnly);
  await seed.call('PATCH', '/api/v1/models/stamper', groupOnly);

  await s.step('sign in: the centred composer on an empty chat', async () => {
    await signIn(s, ann);
    await s.goto('/', { waitFor: INPUT });
    await page.waitForSelector('[data-testid="composer"]', { visible: true });
    if (!(await page.$('.composer--centered'))) throw new Error('the composer is not centred on an empty chat');
    // The code interpreter is on: its chip shows; web search is off on the server: no chip.
    await page.waitForSelector('[data-testid="composer-chip-CodeInterpreter"]', { visible: true });
    await page.waitForSelector('[data-testid="composer-chip-tools"]', { visible: true });
    if (await page.$('[data-testid="composer-chip-WebSearch"]')) throw new Error('web search chip shown while the server has it off');
    if (!(await page.$('[data-testid="composer-attach"]'))) throw new Error('no attach button');
    if (!(await page.$eval('[data-testid="composer-send"]', (b) => b.disabled))) throw new Error('send is enabled with nothing to send');
    const focused = await page.evaluate(() => document.activeElement?.id);
    if (focused !== 'composer-input') throw new Error(`the input is not focused (${focused})`);
    await s.idle();
    await shots('composer-empty');
    await axe(s, 'composer-empty');
    await noSidewaysScroll(s, 'composer-empty');
  });

  await s.step('multiline: Shift+Enter adds a line, the box grows, Enter with nothing does nothing', async () => {
    const h0 = await page.$eval(INPUT, (el) => el.offsetHeight);
    await typeIn('first line');
    await page.keyboard.down('Shift');
    await page.keyboard.press('Enter');
    await page.keyboard.press('Enter');
    await page.keyboard.up('Shift');
    await page.keyboard.type('third line');
    if ((await value()) !== 'first line\n\nthird line') throw new Error(`unexpected value ${JSON.stringify(await value())}`);
    const h1 = await page.$eval(INPUT, (el) => el.offsetHeight);
    if (h1 <= h0) throw new Error(`the input did not grow (${h0} -> ${h1})`);
    if (await page.$eval('[data-testid="composer-send"]', (b) => b.disabled)) throw new Error('send disabled with text');
    await clearInput();
    await page.keyboard.press('Enter');
    await sleep(300);
    if ((await count('[data-testid="message-user"]')) !== 0) throw new Error('an empty message was sent');
  });

  await s.step('model picker: search, keyboard choice, recent, compare, default models', async () => {
    await openPicker();
    const all = await page.$$eval('[data-testid="model-option"]', (els) => els.map((e) => e.dataset.model));
    for (const id of ['mock', 'mock-reasoner', 'mock-tools', 'stamper']) if (!all.includes(id)) throw new Error(`model ${id} missing: ${all}`);
    await page.keyboard.type('reason');
    await waitFor(async () => (await count('[data-testid="model-option"]')) === 1, { what: 'one search result' });
    await page.keyboard.press('Enter');
    await waitFor(async () => (await count('[data-testid="model-panel"]')) === 0, { what: 'the picker to close' });
    await waitFor(async () => /mock-reasoner/.test(await page.$eval('[data-testid="model-picker"]', (b) => b.innerText)), { what: 'the new model on the button' });
    const focus = await page.evaluate(() => document.activeElement?.dataset?.testid);
    if (focus !== 'model-picker') throw new Error(`focus did not return to the picker (${focus})`);
    await page.click('[data-testid="model-picker"]');
    await page.waitForSelector('[data-testid="model-panel"]', { visible: true });
    const groups = await page.$$eval('.composer-models-list [role="group"]', (els) => els.map((e) => e.getAttribute('aria-label')));
    if (groups[0] !== 'Recent') throw new Error(`no recent group: ${groups}`);
    // Compare: add a second model.
    await page.click('.composer-models-foot [role="switch"]');
    await page.click('[data-testid="model-option"][data-model="mock"]');
    await page.waitForSelector('[data-testid="model-selected"]', { visible: true });
    if ((await count('[data-testid="model-selected"] .ui-chip')) !== 2) throw new Error('two models not selected');
    await waitFor(async () => /\+1/.test(await page.$eval('[data-testid="model-picker"]', (b) => b.innerText)), { what: '+1 on the button' });
    await shots('composer-models', {
      prepare: async () => {
        await page.click('[data-testid="model-picker"]');
        await waitFor(async () => (await count('[data-testid="model-panel"]')) === 0, { what: 'the picker to close' });
        await page.click('[data-testid="model-picker"]');
        await page.waitForSelector('[data-testid="model-panel"]', { visible: true });
      },
    });
    await page.click('[data-testid="model-picker"]');
    await page.click('[data-testid="model-picker"]');
    await page.waitForSelector('[data-testid="model-panel"]', { visible: true });
    await axe(s, 'composer-models');
    await page.click('[data-testid="model-set-default"]');
    await waitFor(async () => (await page.$eval('[data-testid="model-set-default"]', (b) => b.innerText)).includes('Your default'), { what: 'saved default' });
    await waitFor(async () => JSON.stringify((await seed.call('GET', '/api/v1/me/settings', undefined, ann)).defaultModelIds) === '["mock-reasoner","mock"]', {
      what: 'defaultModelIds stored',
    });
    await page.click('.composer-models-foot [role="switch"]');
    await closePopover();
    await waitFor(async () => !/\+1/.test(await page.$eval('[data-testid="model-picker"]', (b) => b.innerText)), { what: 'one model again' });
    // A new chat starts with the saved default models.
    await s.goto('/', { waitFor: INPUT });
    await waitFor(async () => /mock-reasoner[\s\S]*\+1/.test(await page.$eval('[data-testid="model-picker"]', (b) => b.innerText)), { what: 'the defaults on a new chat' });
    // Back to `mock` alone, as the default.
    await page.click('[data-testid="model-picker"]');
    await page.waitForSelector('[data-testid="model-panel"]', { visible: true });
    await page.click('.composer-models-foot [role="switch"]');
    await page.click('[data-testid="model-option"][data-model="mock"]');
    await waitFor(async () => (await count('[data-testid="model-panel"]')) === 0, { what: 'the picker to close' });
    await page.click('[data-testid="model-picker"]');
    await page.waitForSelector('[data-testid="model-panel"]', { visible: true });
    await page.click('[data-testid="model-set-default"]');
    await waitFor(async () => (await page.$eval('[data-testid="model-set-default"]', (b) => b.innerText)).includes('Your default'), { what: 'saved default' });
    await closePopover();
    await openPicker();
    await page.keyboard.type('no-such-model');
    await page.waitForSelector('.composer-models-empty', { visible: true });
    await closePopover();
  });

  await s.step('/ inserts a saved prompt with its variables filled', async () => {
    await typeIn('/');
    await page.waitForSelector('[data-testid="composer-suggest"]', { visible: true });
    await waitFor(async () => (await count('[data-testid="composer-suggest-row"]')) === 2, { what: 'two prompts listed' });
    await page.keyboard.type('gr');
    await waitFor(async () => (await count('[data-testid="composer-suggest-row"]')) === 1, { what: 'the /greet prompt' });
    if (!(await attr(INPUT, 'aria-activedescendant'))) throw new Error('no active option on the input');
    await shots('composer-prompts', {
      prepare: async () => {
        await page.focus(INPUT);
        await page.waitForSelector('[data-testid="composer-suggest"]', { visible: true });
      },
    });
    await page.focus(INPUT);
    await axe(s, 'composer-prompts');
    await page.keyboard.press('Enter');
    await waitFor(async () => (await value()).startsWith('Say hello to Ann Writer about'), { what: 'the prompt text' });
    const sel = await page.$eval(INPUT, (el) => el.value.slice(el.selectionStart, el.selectionEnd));
    if (sel !== '{{topic}}') throw new Error(`selection is ${JSON.stringify(sel)}`);
    await page.keyboard.type('ducks');
    if ((await value()) !== 'Say hello to Ann Writer about ducks') throw new Error(`value ${JSON.stringify(await value())}`);
    if ((await count('[data-testid="composer-suggest"]')) !== 0) throw new Error('the list stayed open');
    await clearInput();
    await page.keyboard.type('/br');
    await page.waitForSelector('[data-testid="composer-suggest"]', { visible: true });
    await page.keyboard.press('Escape');
    await waitFor(async () => (await count('[data-testid="composer-suggest"]')) === 0, { what: 'the list to close' });
    if ((await value()) !== '/br') throw new Error('Escape changed the text');
    await clearInput();
    await page.keyboard.type('see /etc');
    await sleep(300);
    if ((await count('[data-testid="composer-suggest"]')) !== 0) throw new Error('the list opened inside a sentence');
    await clearInput();
  });

  await s.step('attach files: upload progress, the server reading the file, image preview, remove', async () => {
    await page.evaluate(() => {
      window.__seen = {};
      new MutationObserver(() => {
        for (const el of document.querySelectorAll('[data-testid="composer-file"]')) {
          const name = el.querySelector('.composer-file-name')?.textContent;
          const list = (window.__seen[name] ||= []);
          if (list.at(-1) !== el.dataset.status) list.push(el.dataset.status);
        }
      }).observe(document.body, { subtree: true, childList: true, attributes: true, attributeFilter: ['data-status'] });
    });
    const input = await page.$('[data-testid="composer-file-input"]');
    const big = '# Notes\nKiwis are flightless birds from New Zealand.\n' + 'Kiwi facts. '.repeat(250000);
    await input.uploadFile(file('notes.md', big), file('pixel.png', PNG));
    await waitFor(async () => (await count('[data-testid="composer-file"]')) === 2, { what: 'two attachments' });
    await page.waitForSelector('[data-testid="composer-file"] [role="progressbar"]', { visible: true });
    await waitFor(async () => page.$$eval('[data-testid="composer-file"]', (els) => els.every((e) => e.dataset.status === 'ready')), {
      timeout: 60000,
      what: 'both files ready',
    });
    const seen = await seenStatuses();
    if (seen['notes.md'][0] !== 'uploading' || !seen['notes.md'].includes('reading') || seen['notes.md'].at(-1) !== 'ready') {
      throw new Error(`notes.md went ${seen['notes.md']} (want uploading … reading … ready)`);
    }
    if (seen['pixel.png'].includes('reading')) throw new Error('an image was read like a document');
    if (!(await page.$('[data-testid="composer-file"] .composer-file-thumb img'))) throw new Error('no image preview');
    await page.click('[data-testid="composer-file"]:nth-child(2) [data-testid="composer-file-remove"]');
    await waitFor(async () => (await count('[data-testid="composer-file"]')) === 1, { what: 'one attachment left' });
  });

  await s.step('a failed upload can be tried again; the server\'s limits are checked first', async () => {
    // The first upload attempt meets a server error.
    await page.setRequestInterception(true);
    let failed = false;
    const once = (req) => {
      if (!failed && req.method() === 'POST' && new URL(req.url()).pathname === '/api/v1/files') {
        failed = true;
        req.respond({
          status: 503,
          contentType: 'application/problem+json',
          body: JSON.stringify({ type: 'about:blank', title: 'Unavailable', status: 503, code: 'unavailable', detail: 'Storage is busy, try again.', requestId: 'x', errors: [] }),
        });
      } else {
        req.continue();
      }
    };
    page.on('request', once);
    s.expectHttp(503, /^\/api\/v1\/files$/, 'POST');
    const input = await page.$('[data-testid="composer-file-input"]');
    await input.uploadFile(file('retry.txt', 'try me again'));
    await page.waitForSelector('[data-testid="composer-file"][data-status="failed"]', { visible: true });
    const err = await page.$eval('[data-testid="composer-file"][data-status="failed"] [data-testid="composer-file-status"]', (e) => e.textContent);
    if (!/Storage is busy/.test(err)) throw new Error(`error text: ${err}`);
    await shots('composer-attachments');
    await axe(s, 'composer-attachments');
    await noSidewaysScroll(s, 'composer-attachments');
    await page.click('[data-testid="composer-file-retry"]');
    await waitFor(async () => page.$$eval('[data-testid="composer-file"]', (els) => els.every((e) => e.dataset.status === 'ready')), { what: 'the retry worked', timeout: 30000 });
    page.off('request', once);
    await page.setRequestInterception(false);
    await page.click('[data-testid="composer-file"]:nth-child(2) [data-testid="composer-file-remove"]');
    // Extensions the server refuses never start uploading (GET /instance limits).
    await seed.settings('uploads', { allowedExtensions: ['md', 'txt', 'png'] });
    await s.navigating(() => page.reload({ waitUntil: 'domcontentloaded' }));
    await page.waitForSelector('[data-testid="composer-file-input"]');
    await (await page.$('[data-testid="composer-file-input"]')).uploadFile(file('tool.exe', 'MZ'));
    await waitFor(() => page.evaluate(() => /tool\.exe: this type of file can't be attached/.test(document.querySelector('.ui-toasts')?.innerText || '')), { what: 'the toast' });
    if ((await count('[data-testid="composer-file"]')) !== 0) throw new Error('a refused file was attached');
    await seed.settings('uploads', { allowedExtensions: [] });
    await s.navigating(() => page.reload({ waitUntil: 'domcontentloaded' }));
    await page.waitForSelector(INPUT, { visible: true });
  });

  await s.step('attach files: paste and drag and drop', async () => {
    await page.click(INPUT);
    await page.evaluate(() => {
      const dt = new DataTransfer();
      dt.items.add(new File(['pasted body text'], 'pasted.txt', { type: 'text/plain' }));
      document.querySelector('#composer-input').dispatchEvent(new ClipboardEvent('paste', { clipboardData: dt, bubbles: true, cancelable: true }));
    });
    await waitFor(async () => (await count('[data-testid="composer-file"]')) === 1, { what: 'the pasted file' });
    await page.evaluate(() => {
      const dt = new DataTransfer();
      dt.items.add(new File(['dropped body text'], 'dropped.txt', { type: 'text/plain' }));
      window.__drop = dt;
      document.querySelector('.chat-layout').dispatchEvent(new DragEvent('dragenter', { dataTransfer: dt, bubbles: true, cancelable: true }));
    });
    await page.waitForSelector('[data-testid="composer-drop"]', { visible: true });
    await page.evaluate(() => {
      document.querySelector('.chat-layout').dispatchEvent(new DragEvent('drop', { dataTransfer: window.__drop, bubbles: true, cancelable: true }));
    });
    await waitFor(async () => (await count('[data-testid="composer-drop"]')) === 0, { what: 'the drop overlay to close' });
    await waitFor(async () => (await count('[data-testid="composer-file"]')) === 2, { what: 'the dropped file' });
    await waitFor(async () => page.$$eval('[data-testid="composer-file"]', (els) => els.every((e) => e.dataset.status === 'ready')), { timeout: 30000, what: 'uploads ready' });
    const names = await page.$$eval('[data-testid="composer-file"] .composer-file-name', (els) => els.map((e) => e.textContent));
    if (names.join(',') !== 'pasted.txt,dropped.txt') throw new Error(`names ${names}`);
    await page.click('[data-testid="composer-file"]:nth-child(2) [data-testid="composer-file-remove"]');
    await waitFor(async () => (await count('[data-testid="composer-file"]')) === 1, { what: 'one file' });
  });

  await s.step('# attaches a knowledge base, an earlier file and a web page', async () => {
    await typeIn('Summarise #Hand');
    await page.waitForSelector('[data-testid="composer-suggest"]', { visible: true });
    await waitFor(async () => (await rows()).includes('Handbook'), { what: 'the Handbook row' });
    await page.keyboard.press('Enter');
    await page.waitForSelector('[data-testid="composer-file"] .composer-file-name', { visible: true });
    await waitFor(async () => (await page.$$eval('[data-testid="composer-file"]', (els) => els.map((e) => e.innerText).join('|'))).includes('Handbook'), { what: 'Handbook attached' });
    if ((await value()) !== 'Summarise ') throw new Error(`value ${JSON.stringify(await value())}`);
    await page.keyboard.type('#notes');
    await waitFor(async () => (await rows()).includes('notes.md'), { what: 'the notes.md row (uploaded earlier)' });
    await shots('composer-knowledge', {
      prepare: async () => {
        await page.focus(INPUT);
        await page.waitForSelector('[data-testid="composer-suggest"]', { visible: true });
      },
    });
    await page.focus(INPUT);
    await axe(s, 'composer-knowledge');
    await page.keyboard.press('Enter');
    await waitFor(async () => (await count('[data-testid="composer-file"]')) === 3, { what: 'notes.md attached from #' });
    // A web address is attached as a page (the server reads it when the message is sent): then removed again here.
    await page.keyboard.type('#https://example.org/report');
    await waitFor(async () => (await rows()).includes('Attach this web page'), { what: 'the web page row' });
    await page.keyboard.press('Enter');
    await waitFor(async () => (await page.$$eval('[data-testid="composer-file-status"]', (els) => els.map((e) => e.textContent))).includes('Web page, read when sent'), { what: 'the page attached' });
    await page.click('[data-testid="composer-file"]:nth-child(4) [data-testid="composer-file-remove"]');
    await waitFor(async () => (await count('[data-testid="composer-file"]')) === 3, { what: 'the page removed' });
    await page.click('[data-testid="composer-chip-knowledge"]');
    await page.waitForSelector('[data-testid="composer-suggest"]', { visible: true });
    if (!(await value()).endsWith('#')) throw new Error(`value ${JSON.stringify(await value())}`);
    await page.keyboard.press('Backspace');
    await waitFor(async () => (await count('[data-testid="composer-suggest"]')) === 0, { what: 'the list to close' });
  });

  let chatId;
  await s.step('send with files, knowledge, Run code and a tool: the request carries them', async () => {
    await page.click('[data-testid="composer-chip-CodeInterpreter"]');
    if ((await attr('[data-testid="composer-chip-CodeInterpreter"]', 'aria-pressed')) !== 'true') throw new Error('chip not pressed');
    await page.click('[data-testid="composer-chip-tools"]');
    await page.waitForSelector('[data-testid="composer-options"]', { visible: true });
    await page.waitForSelector(`[data-testid="composer-tool"][data-tool="server:${office.toolServer.id}"] [role="switch"]`, { visible: true });
    const listed = await page.$$eval('[data-testid="composer-tool"]', (els) => els.map((e) => e.dataset.tool));
    if (listed.includes('builtin:web_search') || listed.includes('builtin:code_run')) throw new Error(`feature tools listed: ${listed}`);
    await page.click(`[data-testid="composer-tool"][data-tool="server:${office.toolServer.id}"] [role="switch"]`);
    await closePopover();
    await waitFor(async () => (await page.$eval('[data-testid="composer-chip-tools"]', (e) => e.innerText)).includes('1'), { what: 'Tools · 1' });
    await page.click(INPUT);
    await page.keyboard.type('the kiwi notes, please');
    sends.length = 0;
    await page.keyboard.press('Enter');
    await page.waitForSelector('[data-testid="message-user"]', { visible: true });
    await waitFor(async () => (await value()) === '' && (await count('[data-testid="composer-file"]')) === 0, { what: 'a cleared draft' });
    await waitFor(() => sends.length === 1, { what: 'the send request' });
    const body = sends[0];
    if (JSON.stringify(body.models) !== '["mock"]') throw new Error(`models ${JSON.stringify(body.models)}`);
    if (body.features?.codeInterpreter !== true) throw new Error(`features ${JSON.stringify(body.features)}`);
    const kinds = (body.attachments || []).map((a) => `${a.type}:${a.name}`).sort();
    if (kinds.join(',') !== 'file:notes.md,file:pasted.txt,knowledge_base:Handbook') throw new Error(`attachments ${kinds}`);
    if (body.attachments.find((a) => a.type === 'knowledge_base').knowledgeBaseId !== kb.id) throw new Error('wrong knowledge base');
    if (JSON.stringify(body.toolIds) !== JSON.stringify([`server:${office.toolServer.id}`])) throw new Error(`toolIds ${JSON.stringify(body.toolIds)}`);
    if (!/^Summarise\s+the kiwi notes, please$/.test(body.content)) throw new Error(`content ${JSON.stringify(body.content)}`);
    // The new chat remembers the switches and tools.
    const created = creates.at(-1);
    if (created.features?.codeInterpreter !== true || created.toolIds?.length !== 1) throw new Error(`chat created with ${JSON.stringify(created)}`);
    await waitPath(s, /^\/c\/[0-9a-f-]{36}$/);
    chatId = pathOf(s).split('/')[2];
    await streamingDone();
    await page.waitForSelector('.composer--docked', { visible: true });
    const shown = await page.$$eval('[data-testid="message-attachment"]', (els) => els.map((e) => e.textContent.trim()).sort());
    if (shown.length !== 3 || !shown.includes('notes.md') || !shown.includes('pasted.txt')) throw new Error(`question attachments ${shown}`);
    // Formerly backend gap ar-chat-2, fixed by atrium-server (reports/as-fix-gaps-2.md).
    if (!shown.includes('Handbook')) throw new Error(`the knowledge base is not named: ${shown}`);
  });

  await s.step('docked composer: options panel and tags; stop while streaming', async () => {
    await page.waitForSelector('[data-testid="composer-tag-CodeInterpreter"]', { visible: true });
    await page.waitForSelector('[data-testid="composer-tag-tools"]', { visible: true });
    await page.click('[data-testid="composer-options-btn"]');
    await page.waitForSelector('[data-testid="composer-options"]', { visible: true });
    if ((await attr('[data-testid="composer-switch-CodeInterpreter"] [role="switch"]', 'aria-checked')) !== 'true') throw new Error('Run code not on in the panel');
    await shots('composer-docked', {
      prepare: async () => {
        await page.click('[data-testid="composer-options-btn"]');
        await waitFor(async () => (await count('[data-testid="composer-options"]')) === 0, { what: 'the panel to close' });
        await page.click('[data-testid="composer-options-btn"]');
        await page.waitForSelector('[data-testid="composer-options"]', { visible: true });
      },
    });
    await page.click('[data-testid="composer-options-btn"]');
    await page.click('[data-testid="composer-options-btn"]');
    await page.waitForSelector('[data-testid="composer-options"]', { visible: true });
    await axe(s, 'composer-docked');
    await page.click('[data-testid="composer-switch-CodeInterpreter"] [role="switch"]');
    await page.click(`[data-testid="composer-tool"][data-tool="server:${office.toolServer.id}"] [role="switch"]`);
    await closePopover();
    await waitFor(async () => (await count('.composer-tags .composer-tag')) === 0, { what: 'the tags to go' });
    await noSidewaysScroll(s, 'composer-docked');
    sends.length = 0;
    await typeIn('Tell me a long story');
    await page.keyboard.press('Enter');
    await page.waitForSelector('[data-testid="composer-stop"]', { visible: true });
    if (await page.$('[data-testid="composer-send"]')) throw new Error('send shown while streaming');
    await page.keyboard.type('next question');
    await page.keyboard.press('Enter');
    await sleep(200);
    if (sends.length !== 1) throw new Error('a second message was sent while streaming');
    if (sends[0].features?.codeInterpreter !== false || sends[0].toolIds) throw new Error(`switched-off features sent: ${JSON.stringify(sends[0])}`);
    await page.click('[data-testid="composer-stop"]');
    await streamingDone();
    if ((await value()) !== 'next question') throw new Error('the draft was lost');
    await clearInput();
  });

  // A web page attached with # goes out with the message; the server reads it when the reply starts (web-search.md
  // Rule 7). An address the server may not read (loopback: user-supplied URLs reach public addresses only, Rule 9) is
  // refused without a connection, and the reply says so.
  const attachPage = async (url, question) => {
    await clearInput();
    await page.keyboard.type(`#${url}`);
    await waitFor(async () => (await rows()).includes('Attach this web page'), { what: 'the web page row' });
    await page.keyboard.press('Enter');
    await waitFor(async () => (await page.$$eval('[data-testid="composer-file-status"]', (els) => els.map((e) => e.textContent))).includes('Web page, read when sent'), { what: 'the page attached' });
    if ((await value()) !== '') throw new Error(`value ${JSON.stringify(await value())}`);
    await page.keyboard.type(question);
    sends.length = 0;
    scrapes.length = 0;
    await page.keyboard.press('Enter');
    await waitFor(() => sends.length === 1, { what: 'the send request' });
    const pages = (sends[0].attachments || []).filter((a) => a.type === 'web_page');
    if (pages.length !== 1 || pages[0].url !== url) throw new Error(`attachments ${JSON.stringify(sends[0].attachments)}`);
    await streamingDone();
    await waitFor(async () => (await count('[data-testid="composer-file"]')) === 0, { what: 'a cleared draft' });
  };
  await s.step('a web page attached with # is sent with the message; one the server may not read is reported', async () => {
    const LOCAL = 'http://127.0.0.1/kiwi-report';
    await attachPage(LOCAL, 'What does the local page say?');
    await waitFor(() => page.$$eval('[data-testid="message-assistant"]', (els) => /Could not read|could not be read/.test(els.at(-1).innerText)), { what: 'the unreadable page reported' });
    // The stored reply keeps the failed step (written when the run ends).
    const chat = pathOf(s).split('/')[2];
    await waitFor(async () => {
      const thread = await seed.call('GET', `/api/v1/chats/${chat}/thread`, undefined, ann);
      return thread.items.flatMap((m) => m.statusSteps || []).some((x) => x.kind === 'page_fetch' && x.error && x.text.includes(LOCAL));
    }, { what: 'the failed page step stored' });
  });

  // BACKEND-GAP ar-audit-fix-1: a web page attached to a message is fetched with a direct GET in the run
  // (runs/engine/ContextBuilder.webPage) instead of the configured page loader (web-search.md Rule 7: "web_page
  // attachments in runs use the same fetch", Rule 8: `webLoader.engine`), so the local loader below is never asked and
  // the server would connect to the public address itself. Re-enable when fixed.
  const BACKEND_GAP_AR_AUDIT_FIX_1 = true;
  if (!BACKEND_GAP_AR_AUDIT_FIX_1) {
    await s.step('a web page attached and sent is read with the server\'s page loader', async () => {
      await attachPage(PAGE_URL, 'What does the page say?');
      await waitFor(() => scrapes.some((x) => x.url === PAGE_URL), { what: 'the server loading the page', timeout: 30000 });
      if (scrapes[0].auth !== 'Bearer fc-local-key') throw new Error(`loader auth ${scrapes[0].auth}`);
      await waitFor(() => page.$$eval('[data-testid="message-assistant"]', (els) => els.at(-1).innerText.includes('Kiwi harvest report')), { what: 'the page read' });
    });
  } else {
    console.error(`[${s.tag}] skipped: "a web page attached and sent is read with the server's page loader" (BACKEND-GAP ar-audit-fix-1)`);
  }

  await s.step('web search: offered once the server enables it', async () => {
    await seed.settings('web-search', { enabled: true, engine: 'duckduckgo' });
    await s.goto('/', { waitFor: INPUT });
    await page.waitForSelector('[data-testid="composer-chip-WebSearch"]', { visible: true });
    await page.click('[data-testid="composer-chip-WebSearch"]');
    if ((await attr('[data-testid="composer-chip-WebSearch"]', 'aria-pressed')) !== 'true') throw new Error('web search chip not pressed');
    await page.click('[data-testid="composer-chip-WebSearch"]');
    await seed.settings('web-search', { enabled: false });
    await s.goto('/', { waitFor: INPUT });
    await waitFor(async () => !(await page.$('[data-testid="composer-chip-WebSearch"]')), { what: 'the chip gone again' });
  });

  await s.step('"send with Enter" off: Enter adds a line, Ctrl+Enter sends', async () => {
    await seed.call('PATCH', '/api/v1/me/settings', { sendWithEnter: false }, ann);
    await waitFor(async () => /Ctrl\+Enter to send/.test(await page.$eval('#composer-hint', (e) => e.textContent)), { what: 'the setting reaches the open page' });
    await typeIn('one');
    await page.keyboard.press('Enter');
    await page.keyboard.type('two');
    if ((await value()) !== 'one\ntwo') throw new Error(`value ${JSON.stringify(await value())}`);
    if ((await count('[data-testid="message-user"]')) !== 0) throw new Error('Enter sent the message');
    await page.keyboard.down('Control');
    await page.keyboard.press('Enter');
    await page.keyboard.up('Control');
    await page.waitForSelector('[data-testid="message-user"]', { visible: true });
    await waitPath(s, /^\/c\/[0-9a-f-]{36}$/);
    await waitFor(async () => (await page.$$eval('[data-testid="message-assistant"]', (els) => els.map((e) => e.dataset.status))).join() === 'completed', {
      what: 'the reply',
      timeout: 40000,
    });
    await streamingDone();
    await seed.call('PATCH', '/api/v1/me/settings', { sendWithEnter: true }, ann);
  });

  await s.step('a user without the rights: no attach, compare or Run code; no models yet', async () => {
    await signOut(s);
    await signIn(s, robin);
    await s.goto('/', { waitFor: INPUT });
    await s.idle();
    for (const sel of ['[data-testid="composer-attach"]', '[data-testid="composer-chip-CodeInterpreter"]']) {
      if (await page.$(sel)) throw new Error(`${sel} shown without the permission`);
    }
    if (!/No model/.test(await page.$eval('[data-testid="model-picker"]', (b) => b.innerText))) throw new Error('a model is shown');
    // Without chat.web_pages a web address is not offered as an attachment.
    await typeIn('#https://93.184.215.14/kiwi-report');
    await sleep(500);
    if ((await rows()).includes('Attach this web page')) throw new Error('web page offered without chat.web_pages');
    await clearInput();
    await page.click('[data-testid="model-picker"]');
    await page.waitForSelector('.composer-models-empty', { visible: true });
    const empty = await page.$eval('.composer-models-empty', (e) => e.innerText);
    if (!/No models yet[\s\S]*administrator/.test(empty)) throw new Error(`empty text: ${empty}`);
    if (await page.$('.composer-models-foot [role="switch"]')) throw new Error('compare offered without the permission');
    await closePopover();
    await page.evaluate(() => {
      const dt = new DataTransfer();
      dt.items.add(new File(['x'], 'x.txt', { type: 'text/plain' }));
      document.querySelector('.chat-layout').dispatchEvent(new DragEvent('drop', { dataTransfer: dt, bubbles: true, cancelable: true }));
    });
    await waitFor(() => page.evaluate(() => /permission to attach/.test(document.querySelector('.ui-toasts')?.innerText || '')), { what: 'the permission toast' });
    if ((await count('[data-testid="composer-file"]')) !== 0) throw new Error('a file was attached');
  });

  await s.step('the user gets a shared model and can send', async () => {
    await seed.call('PATCH', '/api/v1/models/mock', { name: 'Team assistant', access: { everyone: 'read', grants: [] } });
    await waitFor(async () => /Team assistant/.test(await page.$eval('[data-testid="model-picker"]', (b) => b.innerText)), { what: 'the shared model arrives live', timeout: 15000 });
    sends.length = 0;
    await typeIn('Hello from Robin');
    await page.keyboard.press('Enter');
    await page.waitForSelector('[data-testid="message-user"]', { visible: true });
    await waitFor(() => sends.length === 1, { what: 'the send request' });
    await waitPath(s, /^\/c\/[0-9a-f-]{36}$/);
    await waitFor(async () => (await page.$$eval('[data-testid="message-assistant"]', (els) => els.map((e) => e.dataset.status))).join() === 'completed', {
      what: 'the reply',
      timeout: 40000,
    });
    await streamingDone();
    if (JSON.stringify(sends[0]?.models) !== '["mock"]') throw new Error(`models ${JSON.stringify(sends[0]?.models)}`);
    await waitFor(async () => (await count('.ui-toast')) === 0, { timeout: 10000, what: 'toasts to go' });
    await shots('composer-user');
    await axe(s, 'composer-user');
    await noSidewaysScroll(s, 'composer-user');
  });

  fs.rmSync(tmp, { recursive: true, force: true });
  await office.close();
  loader.close();
  await finish(s);
} catch (err) {
  fs.rmSync(tmp, { recursive: true, force: true });
  await office?.close();
  loader.close();
  await finish(s, err);
}
