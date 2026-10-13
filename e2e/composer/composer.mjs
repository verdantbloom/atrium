// Composer e2e: the centred and docked composer against the real backend and the mock LLM.
// Multiline input and Enter/Shift+Enter (and the Ctrl+Enter setting), the model picker (search, recent, compare,
// default), `/` prompts, `#` knowledge and files, attachments (button, paste, drop, progress, failure, remove),
// feature toggles (code, web search), sending with options, stop while streaming, the temporary chat, and a user
// without the permissions.
//
//   node e2e/composer/composer.mjs http://127.0.0.1:21230
// Screenshots go to $ATRIUM_SHOTS (default reports/atrium-composer).
import { spawn } from 'node:child_process';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { DESKTOP, api, apiToken, axe, finish, launch, noSidewaysScroll, pathOf, signIn, signOut, sleep, waitFor, waitPath } from '../lib.mjs';

const HERE = path.dirname(fileURLToPath(import.meta.url));
const SHOTS = process.env.ATRIUM_SHOTS || path.resolve(HERE, '../../../reports/atrium-composer');
const base = process.argv[2];
const s = await launch(base, { tag: 'composer', out: SHOTS });
const { page } = s;

const INPUT = '#composer-input';

// The harness's fake OpenAPI tool server (one of our ports: the backend's + 2), so the server lists a tool.
const TOOLS_PORT = Number(new URL(base).port) + 2;
const toolServer = spawn(process.execPath, [path.resolve(HERE, '../../../harness/fakes/tools-upstream/server.mjs'), String(TOOLS_PORT)], {
  stdio: 'ignore',
});
const stopToolServer = () => {
  try {
    toolServer.kill();
  } catch {}
};
process.on('exit', stopToolServer);
const tmp = fs.mkdtempSync(path.join(os.tmpdir(), 'atrium-composer-'));
const file = (name, content) => {
  const p = path.join(tmp, name);
  fs.writeFileSync(p, content);
  return p;
};
// A 1×1 PNG.
const PNG = Buffer.from('iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg==', 'base64');

// Screenshots at 1440×900 and 390×844 without switching the page to mobile emulation (that reloads the page and
// would lose the draft, open lists and attachments being shown). Layout follows the width (phones are <= 760 px).
async function shots(s, dir, name, { prepare } = {}) {
  fs.mkdirSync(dir, { recursive: true });
  for (const [label, vp] of [['1440', DESKTOP], ['390', { width: 390, height: 844, deviceScaleFactor: 2 }]]) {
    await page.setViewport(vp);
    await sleep(250);
    if (prepare) await prepare(label);
    await sleep(200);
    await page.screenshot({ path: path.join(dir, `${name}-${label}.png`) });
  }
  await page.setViewport(DESKTOP);
  await sleep(200);
}

const value = () => page.$eval(INPUT, (el) => el.value);
const count = (sel) => page.$$eval(sel, (els) => els.length);
const visible = (sel) => page.$(sel).then((h) => (h ? h.isVisible() : false));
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
/** Open the model picker and wait until its search field has focus. */
async function openPicker() {
  await page.click('[data-testid="model-picker"]');
  await page.waitForSelector('[data-testid="model-panel"]', { visible: true });
  await waitFor(() => page.evaluate(() => document.activeElement?.id === 'composer-models-q'), { what: 'focus in the model search' });
}
async function closePopover() {
  await page.keyboard.press('Escape');
  await waitFor(async () => (await count('.ui-popover')) === 0, { what: 'the popover to close' });
}

// The completion requests the page sends (to check what the composer put in them).
const completions = [];
page.on('request', (r) => {
  if (r.method() === 'POST' && new URL(r.url()).pathname === '/api/chat/completions') {
    try {
      completions.push(JSON.parse(r.postData() || '{}'));
    } catch {}
  }
});

let token;
let kb;
try {
  await s.step('seed: a prompt, a knowledge base and a restricted user', async () => {
    token = await apiToken(base);
    await api(base, token, 'POST', '/api/v1/prompts/create', {
      command: 'greet',
      name: 'Greeting',
      content: 'Say hello to {{USER_NAME}} about {{topic}}',
    });
    await api(base, token, 'POST', '/api/v1/prompts/create', { command: 'brief', name: 'Briefing', content: 'Write a short brief.' });
    kb = await api(base, token, 'POST', '/api/v1/knowledge/create', { name: 'Handbook', description: 'Team policies' });
    const perms = await api(base, token, 'GET', '/api/v1/users/default/permissions');
    perms.chat = { ...perms.chat, file_upload: false, temporary: false, multiple_models: false };
    perms.features = { ...perms.features, code_interpreter: false };
    await api(base, token, 'POST', '/api/v1/users/default/permissions', perms);
    await api(base, token, 'POST', '/api/v1/auths/add', { name: 'Robin', email: 'robin@atrium.test', password: 'robin-pass-1', role: 'user' });
    await waitFor(() => fetch(`http://127.0.0.1:${TOOLS_PORT}/health`).then((r) => r.ok, () => false), { what: 'the fake tool server' });
    await api(base, token, 'POST', '/api/v1/configs/tool_servers', {
      TOOL_SERVER_CONNECTIONS: [
        {
          url: `http://127.0.0.1:${TOOLS_PORT}/a`,
          path: 'openapi.json',
          auth_type: 'none',
          key: '',
          config: { enable: true, access_grants: [] },
          info: { id: 'weather', name: 'Weather API', description: 'Forecasts and alerts' },
          spec_type: 'url',
        },
      ],
    });
    const tools = await api(base, token, 'GET', '/api/v1/tools/');
    if (!tools.some((t) => t.id === 'server:weather')) throw new Error(`tools: ${JSON.stringify(tools)}`);
  });

  await s.step('sign in: the centred composer on an empty chat', async () => {
    await signIn(s);
    await s.goto('/', { waitFor: INPUT });
    await page.waitForSelector('[data-testid="composer"]', { visible: true });
    if (!(await page.$('.composer--centered'))) throw new Error('the composer is not centred on an empty chat');
    // Code interpreter is on by default on the server: its chip shows; web search is off: no chip.
    await page.waitForSelector('[data-testid="composer-chip-code_interpreter"]', { visible: true });
    await page.waitForSelector('[data-testid="composer-chip-tools"]', { visible: true });
    if (await page.$('[data-testid="composer-chip-web_search"]')) throw new Error('web search chip shown while the server has it off');
    if (!(await visible('[data-testid="composer-attach"]'))) throw new Error('no attach button');
    if (!(await page.$eval('[data-testid="composer-send"]', (b) => b.disabled))) throw new Error('send is enabled with nothing to send');
    const focused = await page.evaluate(() => document.activeElement?.id);
    if (focused !== 'composer-input') throw new Error(`the input is not focused (${focused})`);
    await s.idle();
    await shots(s, SHOTS, 'composer-empty');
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
    if (pathOf(s) !== '/') throw new Error('navigated while typing');
    await clearInput();
    await page.keyboard.press('Enter');
    await sleep(300);
    if ((await count('[data-testid="message-user"]')) !== 0) throw new Error('an empty message was sent');
  });

  await s.step('model picker: search, keyboard choice, recent, compare, default', async () => {
    await openPicker();
    const all = await page.$$eval('[data-testid="model-option"]', (els) => els.map((e) => e.dataset.model));
    for (const id of ['mock', 'mock-reasoner', 'mock-tools']) if (!all.includes(id)) throw new Error(`model ${id} missing: ${all}`);
    await page.keyboard.type('reason');
    await waitFor(async () => (await count('[data-testid="model-option"]')) === 1, { what: 'one search result' });
    await page.keyboard.press('Enter');
    await waitFor(async () => (await count('[data-testid="model-panel"]')) === 0, { what: 'the picker to close' });
    await waitFor(async () => /mock-reasoner/.test(await page.$eval('[data-testid="model-picker"]', (b) => b.innerText)), { what: 'the new model on the button' });
    const focus = await page.evaluate(() => document.activeElement?.dataset?.testid);
    if (focus !== 'model-picker') throw new Error(`focus did not return to the picker (${focus})`);
    // Reopen: the recent group lists it first; with no query nothing is filtered.
    await page.click('[data-testid="model-picker"]');
    await page.waitForSelector('[data-testid="model-panel"]', { visible: true });
    const groups = await page.$$eval('.composer-models-list [role="group"]', (els) => els.map((e) => e.getAttribute('aria-label')));
    if (groups[0] !== 'Recent') throw new Error(`no recent group: ${groups}`);
    const firstRecent = await page.$eval('.composer-models-list [role="group"] [data-testid="model-option"]', (e) => e.dataset.model);
    if (firstRecent !== 'mock-reasoner') throw new Error(`recent starts with ${firstRecent}`);
    // Compare: add a second model.
    await page.click('.composer-models-foot [role="switch"]');
    await page.click('[data-testid="model-option"][data-model="mock"]');
    await page.waitForSelector('[data-testid="model-selected"]', { visible: true });
    if ((await count('[data-testid="model-selected"] .ui-chip')) !== 2) throw new Error('two models not selected');
    await waitFor(async () => /\+1/.test(await page.$eval('[data-testid="model-picker"]', (b) => b.innerText)), { what: '+1 on the button' });
    await page.waitForSelector('[data-testid="model-panel"]', { visible: true });
    await shots(s, SHOTS, 'composer-models', {
      prepare: async () => {
        // The popover is placed when it opens: reopen it at each size.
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
    // Save both as the default, check the server has it.
    await page.click('[data-testid="model-set-default"]');
    await waitFor(async () => (await page.$eval('[data-testid="model-set-default"]', (b) => b.innerText)).includes('Your default'), { what: 'saved default' });
    // The button shows the choice at once; the server has it once the save lands.
    await waitFor(
      async () => {
        const settings = await api(base, token, 'GET', '/api/v1/users/user/settings');
        return JSON.stringify(settings?.ui?.models) === JSON.stringify(['mock-reasoner', 'mock']);
      },
      { what: 'ui.models stored as ["mock-reasoner", "mock"]' },
    );
    // Compare off keeps the first model.
    await page.click('.composer-models-foot [role="switch"]');
    await closePopover();
    await waitFor(async () => !/\+1/.test(await page.$eval('[data-testid="model-picker"]', (b) => b.innerText)), { what: 'one model again' });
    // A reload starts the new chat from the saved default (two models).
    await s.goto('/', { waitFor: INPUT });
    await waitFor(async () => /mock-reasoner[\s\S]*\+1/.test(await page.$eval('[data-testid="model-picker"]', (b) => b.innerText)), {
      what: 'the default models on a new chat',
    });
    // Back to one model (mock) for the rest of the run, and make it the default.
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
    // No match.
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
    const active = await attr(INPUT, 'aria-activedescendant');
    if (!active) throw new Error('no active option on the input');
    await shots(s, SHOTS, 'composer-prompts', {
      prepare: async () => {
        await page.focus(INPUT);
        await page.waitForSelector('[data-testid="composer-suggest"]', { visible: true });
      },
    });
    await page.focus(INPUT);
    await axe(s, 'composer-prompts');
    await page.keyboard.press('Enter');
    await waitFor(async () => (await value()).startsWith('Say hello to Admin about'), { what: 'the prompt text' });
    // The first unfilled variable is selected: typing replaces it.
    const sel = await page.$eval(INPUT, (el) => el.value.slice(el.selectionStart, el.selectionEnd));
    if (sel !== '{{topic}}') throw new Error(`selection is ${JSON.stringify(sel)}`);
    await page.keyboard.type('ducks');
    if ((await value()) !== 'Say hello to Admin about ducks') throw new Error(`value ${JSON.stringify(await value())}`);
    if ((await count('[data-testid="composer-suggest"]')) !== 0) throw new Error('the list stayed open');
    // Escape dismisses the list and keeps the text.
    await clearInput();
    await page.keyboard.type('/br');
    await page.waitForSelector('[data-testid="composer-suggest"]', { visible: true });
    await page.keyboard.press('Escape');
    await waitFor(async () => (await count('[data-testid="composer-suggest"]')) === 0, { what: 'the list to close' });
    if ((await value()) !== '/br') throw new Error('Escape changed the text');
    // A slash inside a sentence is just text.
    await clearInput();
    await page.keyboard.type('see /etc');
    await sleep(300);
    if ((await count('[data-testid="composer-suggest"]')) !== 0) throw new Error('the list opened inside a sentence');
    await clearInput();
  });

  await s.step('attach files: button with progress, image preview, remove, server error with try again', async () => {
    await page.waitForSelector('[data-testid="composer-file-input"]');
    const input = await page.$('[data-testid="composer-file-input"]');
    await input.uploadFile(file('notes.md', '# Notes\nKiwis are flightless birds from New Zealand.\n'), file('pixel.png', PNG));
    await waitFor(async () => (await count('[data-testid="composer-file"]')) === 2, { what: 'two attachments' });
    await waitFor(async () => (await page.$$eval('[data-testid="composer-file"]', (els) => els.every((e) => e.dataset.status === 'ready'))), {
      timeout: 30000,
      what: 'both uploads ready',
    });
    if (!(await page.$('[data-testid="composer-file"] .composer-file-thumb img'))) throw new Error('no image preview');
    const statuses = await page.$$eval('[data-testid="composer-file-status"]', (els) => els.map((e) => e.textContent));
    if (!statuses.every((t) => /\d+ B$/.test(t))) throw new Error(`statuses ${statuses}`);
    // Remove the image.
    await page.click('[data-testid="composer-file"]:nth-child(2) [data-testid="composer-file-remove"]');
    await waitFor(async () => (await count('[data-testid="composer-file"]')) === 1, { what: 'one attachment left' });
    // The server refuses a file type: the attachment shows the error and can be tried again or removed.
    await api(base, token, 'POST', '/api/v1/retrieval/config/update', { ALLOWED_FILE_EXTENSIONS: ['md', 'txt', 'png'] });
    s.expectHttp(400, /^\/api\/v1\/files\/$/, 'POST');
    await input.uploadFile(file('tool.exe', 'MZ'));
    await waitFor(async () => (await page.$$eval('[data-testid="composer-file"]', (els) => els.some((e) => e.dataset.status === 'failed'))), {
      what: 'a failed attachment',
    });
    const err = await page.$eval('[data-testid="composer-file"][data-status="failed"] [data-testid="composer-file-status"]', (e) => e.textContent);
    if (!/not allowed/i.test(err)) throw new Error(`error text: ${err}`);
    await page.click('[data-testid="composer-file-retry"]');
    await waitFor(async () => (await page.$$eval('[data-testid="composer-file"]', (els) => els.some((e) => e.dataset.status === 'failed'))), {
      what: 'the retry to fail again',
    });
    await shots(s, SHOTS, 'composer-attachments');
    await axe(s, 'composer-attachments');
    await noSidewaysScroll(s, 'composer-attachments');
    await page.click('[data-testid="composer-file"][data-status="failed"] [data-testid="composer-file-remove"]');
    await waitFor(async () => (await count('[data-testid="composer-file"]')) === 1, { what: 'the failed file removed' });
    await api(base, token, 'POST', '/api/v1/retrieval/config/update', { ALLOWED_FILE_EXTENSIONS: [] });
  });

  await s.step('attach files: paste and drag and drop', async () => {
    await page.click(INPUT);
    await page.evaluate(() => {
      const dt = new DataTransfer();
      dt.items.add(new File(['pasted body text'], 'pasted.txt', { type: 'text/plain' }));
      document.querySelector('#composer-input').dispatchEvent(new ClipboardEvent('paste', { clipboardData: dt, bubbles: true, cancelable: true }));
    });
    await waitFor(async () => (await count('[data-testid="composer-file"]')) === 2, { what: 'the pasted file' });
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
    await waitFor(async () => (await count('[data-testid="composer-file"]')) === 3, { what: 'the dropped file' });
    await waitFor(async () => (await page.$$eval('[data-testid="composer-file"]', (els) => els.every((e) => e.dataset.status === 'ready'))), {
      timeout: 30000,
      what: 'all uploads ready',
    });
    const names = await page.$$eval('[data-testid="composer-file"] .composer-file-name', (els) => els.map((e) => e.textContent));
    if (names.join(',') !== 'notes.md,pasted.txt,dropped.txt') throw new Error(`names ${names}`);
    // Keep only notes.md for the send.
    await page.click('[data-testid="composer-file"]:nth-child(3) [data-testid="composer-file-remove"]');
    await page.click('[data-testid="composer-file"]:nth-child(2) [data-testid="composer-file-remove"]');
    await waitFor(async () => (await count('[data-testid="composer-file"]')) === 1, { what: 'one file' });
  });

  await s.step('# picks a knowledge base and an uploaded file', async () => {
    await typeIn('Summarise #Hand');
    await page.waitForSelector('[data-testid="composer-suggest"]', { visible: true });
    await waitFor(async () => (await page.$$eval('[data-testid="composer-suggest-row"]', (els) => els.map((e) => e.innerText).join('|'))).includes('Handbook'), {
      what: 'the Handbook row',
    });
    await page.keyboard.press('Enter');
    await page.waitForSelector('[data-testid="composer-knowledge"]', { visible: true });
    if ((await value()) !== 'Summarise ') throw new Error(`value ${JSON.stringify(await value())}`);
    // Files the user uploaded before are offered too.
    await page.keyboard.type('#pasted');
    await waitFor(async () => (await page.$$eval('[data-testid="composer-suggest-row"]', (els) => els.map((e) => e.innerText).join('|'))).includes('pasted.txt'), {
      what: 'the pasted.txt row',
    });
    await shots(s, SHOTS, 'composer-knowledge', {
      prepare: async () => {
        await page.focus(INPUT);
        await page.waitForSelector('[data-testid="composer-suggest"]', { visible: true });
      },
    });
    await page.focus(INPUT);
    await axe(s, 'composer-knowledge');
    await page.keyboard.press('Enter');
    await waitFor(async () => (await count('[data-testid="composer-file"]')) === 2, { what: 'pasted.txt attached from #' });
    // "Use knowledge" starts a # token.
    await page.click('[data-testid="composer-chip-knowledge"]');
    await page.waitForSelector('[data-testid="composer-suggest"]', { visible: true });
    if (!(await value()).endsWith('#')) throw new Error(`value ${JSON.stringify(await value())}`);
    await page.keyboard.press('Backspace');
    await waitFor(async () => (await count('[data-testid="composer-suggest"]')) === 0, { what: 'the list to close' });
  });

  let chatId;
  await s.step('send with files, knowledge, Run code and a tool: the request carries them', async () => {
    await page.click('[data-testid="composer-chip-code_interpreter"]');
    if ((await attr('[data-testid="composer-chip-code_interpreter"]', 'aria-pressed')) !== 'true') throw new Error('chip not pressed');
    // Tools: the chip opens the list of the user's tools.
    await page.click('[data-testid="composer-chip-tools"]');
    await page.waitForSelector('[data-testid="composer-options"]', { visible: true });
    const toolNames = await page.$$eval('[data-testid="composer-options"] [role="switch"]', (els) => els.map((e) => e.innerText.trim()));
    if (toolNames.join(',') !== 'Weather API') throw new Error(`tools listed: ${toolNames}`);
    await page.click('[data-testid="composer-options"] [role="switch"]');
    await closePopover();
    await waitFor(async () => (await page.$eval('[data-testid="composer-chip-tools"]', (e) => e.innerText)).includes('1'), { what: 'Tools · 1' });
    await page.click(INPUT);
    await page.keyboard.type('the kiwi notes, please');
    completions.length = 0;
    await page.keyboard.press('Enter');
    await page.waitForSelector('[data-testid="message-user"]', { visible: true });
    // The draft is cleared (text, files, knowledge); the toggle stays on.
    await waitFor(async () => (await value()) === '' && (await count('[data-testid="composer-file"]')) === 0, { what: 'a cleared draft' });
    await waitFor(() => completions.length === 1, { what: 'the completion request' });
    const body = completions[0];
    if (body.model !== 'mock') throw new Error(`model ${body.model}`);
    if (body.features?.code_interpreter !== true) throw new Error(`features ${JSON.stringify(body.features)}`);
    const types = (body.files || []).map((f) => `${f.type}:${f.name}`).sort();
    if (types.join(',') !== 'collection:Handbook,file:notes.md,file:pasted.txt') throw new Error(`files ${types}`);
    if ((body.files || []).find((f) => f.type === 'collection')?.id !== kb.id) throw new Error('wrong knowledge id');
    if (JSON.stringify(body.tool_ids) !== '["server:weather"]') throw new Error(`tool_ids ${JSON.stringify(body.tool_ids)}`);
    if (!/Summarise\s+the kiwi notes, please/.test(body.user_message?.content || '')) throw new Error(`content ${body.user_message?.content}`);
    await waitPath(s, /^\/c\/[0-9a-f-]{36}$/);
    chatId = pathOf(s).split('/')[2];
    await streamingDone();
    await page.waitForSelector('.composer--docked', { visible: true });
  });

  await s.step('docked composer: options panel and tags; stop while streaming', async () => {
    // The code toggle stayed on: a tag shows it inside the docked box; clicking it switches it off.
    await page.waitForSelector('.composer-tags .composer-tag', { visible: true });
    await page.click('[data-testid="composer-options-btn"]');
    await page.waitForSelector('[data-testid="composer-options"]', { visible: true });
    const sw = await page.$('[data-testid="composer-options"] [role="switch"]');
    if ((await sw.evaluate((e) => e.getAttribute('aria-checked'))) !== 'true') throw new Error('Run code not on in the panel');
    await shots(s, SHOTS, 'composer-docked', {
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
    // Run code and the tool carried over from the new chat: switch both off.
    const switches = await page.$$eval('[data-testid="composer-options"] [role="switch"]', (els) => els.map((e) => `${e.innerText.trim()}=${e.getAttribute('aria-checked')}`));
    if (switches.join(',') !== 'Run code=true,Weather API=true') throw new Error(`switches ${switches}`);
    for (const h of await page.$$('[data-testid="composer-options"] [role="switch"]')) await h.click();
    await closePopover();
    await waitFor(async () => (await count('.composer-tags .composer-tag')) === 0, { what: 'the tags to go' });
    await noSidewaysScroll(s, 'composer-docked');
    // Stop: the send button turns into Stop while the reply streams.
    completions.length = 0;
    await typeIn('Tell me a long story');
    await page.keyboard.press('Enter');
    await page.waitForSelector('[data-testid="composer-stop"]', { visible: true });
    if (await page.$('[data-testid="composer-send"]')) throw new Error('send shown while streaming');
    // Typing while a reply streams is allowed; Enter does not send a second message.
    await page.keyboard.type('next question');
    await page.keyboard.press('Enter');
    await sleep(200);
    if (completions.length !== 1) throw new Error('a second message was sent while streaming');
    await page.click('[data-testid="composer-stop"]');
    await streamingDone();
    if ((await value()) !== 'next question') throw new Error('the draft was lost');
    await clearInput();
    if (completions[0]?.chat_id !== chatId) throw new Error('the reply was not in the same chat');
  });

  await s.step('temporary chat: the switch keeps the chat out of the history', async () => {
    const before = await api(base, token, 'GET', '/api/v1/chats/');
    await s.goto('/', { waitFor: INPUT });
    await page.waitForSelector('[data-testid="temporary-toggle"]', { visible: true });
    if ((await attr('[data-testid="temporary-toggle"]', 'aria-pressed')) !== 'false') throw new Error('temporary on by default');
    await page.click('[data-testid="temporary-toggle"]');
    await page.waitForFunction(() => document.querySelector('[data-testid="temporary-toggle"]')?.getAttribute('aria-pressed') === 'true');
    await page.waitForSelector(INPUT, { visible: true });
    completions.length = 0;
    await typeIn('This one is not saved');
    await page.keyboard.press('Enter');
    await page.waitForSelector('[data-testid="message-user"]', { visible: true });
    await streamingDone();
    if (!String(completions[0]?.chat_id || '').startsWith('temporary')) throw new Error(`chat_id ${completions[0]?.chat_id}`);
    if (pathOf(s) !== '/') throw new Error(`a temporary chat moved to ${pathOf(s)}`);
    // Still marked during the chat (switching it off asks first: the messages would be gone).
    if ((await attr('[data-testid="temporary-toggle"]', 'aria-pressed')) !== 'true') throw new Error('switch not on mid-chat');
    const after = await api(base, token, 'GET', '/api/v1/chats/');
    if (after.length !== before.length) throw new Error('the temporary chat was saved');
  });

  await s.step('web search: offered once the server enables it', async () => {
    await api(base, token, 'POST', '/api/v1/retrieval/config/update', { web: { ENABLE_WEB_SEARCH: true } });
    await s.goto('/', { waitFor: INPUT });
    await page.waitForSelector('[data-testid="composer-chip-web_search"]', { visible: true });
    await page.click('[data-testid="composer-chip-web_search"]');
    if ((await attr('[data-testid="composer-chip-web_search"]', 'aria-pressed')) !== 'true') throw new Error('web search chip not pressed');
    await page.click('[data-testid="composer-chip-web_search"]');
    await api(base, token, 'POST', '/api/v1/retrieval/config/update', { web: { ENABLE_WEB_SEARCH: false } });
  });

  await s.step('Ctrl+Enter setting: Enter adds a line, Ctrl+Enter sends', async () => {
    const settings = (await api(base, token, 'GET', '/api/v1/users/user/settings')) || {};
    await api(base, token, 'POST', '/api/v1/users/user/settings/update', { ...settings, ui: { ...(settings.ui || {}), ctrlEnterToSend: true } });
    await s.goto('/', { waitFor: INPUT });
    await s.idle();
    await typeIn('one');
    await page.keyboard.press('Enter');
    await page.keyboard.type('two');
    if ((await value()) !== 'one\ntwo') throw new Error(`value ${JSON.stringify(await value())}`);
    if ((await count('[data-testid="message-user"]')) !== 0) throw new Error('Enter sent the message');
    const hint = await page.$eval('#composer-hint', (e) => e.textContent);
    if (!/Ctrl\+Enter to send/.test(hint)) throw new Error(`hint ${hint}`);
    await page.keyboard.down('Control');
    await page.keyboard.press('Enter');
    await page.keyboard.up('Control');
    await page.waitForSelector('[data-testid="message-user"]', { visible: true });
    await streamingDone();
    await api(base, token, 'POST', '/api/v1/users/user/settings/update', { ...settings, ui: { ...(settings.ui || {}), ctrlEnterToSend: false } });
  });

  await s.step('a user without the permissions: no attach, temporary, compare or code; no models yet', async () => {
    await signOut(s);
    await signIn(s, { email: 'robin@atrium.test', password: 'robin-pass-1' });
    await s.goto('/', { waitFor: INPUT });
    await s.idle();
    for (const sel of ['[data-testid="composer-attach"]', '[data-testid="temporary-toggle"]', '[data-testid="composer-chip-code_interpreter"]']) {
      if (await page.$(sel)) throw new Error(`${sel} shown without the permission`);
    }
    // Connection models are private to users until shared: the picker says so.
    if (!/No model/.test(await page.$eval('[data-testid="model-picker"]', (b) => b.innerText))) throw new Error('a model is shown');
    await page.click('[data-testid="model-picker"]');
    await page.waitForSelector('.composer-models-empty', { visible: true });
    const empty = await page.$eval('.composer-models-empty', (e) => e.innerText);
    if (!/No models yet[\s\S]*administrator/.test(empty)) throw new Error(`empty text: ${empty}`);
    if (await page.$('.composer-models-foot [role="switch"]')) throw new Error('compare offered without the permission');
    await closePopover();
    // Dropping a file explains why nothing happens.
    await page.evaluate(() => {
      const dt = new DataTransfer();
      dt.items.add(new File(['x'], 'x.txt', { type: 'text/plain' }));
      document.querySelector('.chat-layout').dispatchEvent(new DragEvent('drop', { dataTransfer: dt, bubbles: true, cancelable: true }));
    });
    await waitFor(() => page.evaluate(() => /permission to attach/.test(document.querySelector('.ui-toasts')?.innerText || '')), { what: 'the permission toast' });
    if ((await count('[data-testid="composer-file"]')) !== 0) throw new Error('a file was attached');
  });

  await s.step('the user gets a shared model and can send', async () => {
    // An administrator shares the connection model `mock` with everyone.
    await api(base, token, 'POST', '/api/v1/models/create', {
      id: 'mock',
      base_model_id: null,
      name: 'Team assistant',
      meta: { description: 'Shared with everyone' },
      params: {},
      access_grants: [{ principal_type: 'user', principal_id: '*', permission: 'read' }],
    });
    await s.goto('/', { waitFor: INPUT });
    await waitFor(async () => /Team assistant/.test(await page.$eval('[data-testid="model-picker"]', (b) => b.innerText)), { what: 'the shared model' });
    await typeIn('Hello from Robin');
    completions.length = 0;
    await page.keyboard.press('Enter');
    await page.waitForSelector('[data-testid="message-user"]', { visible: true });
    await streamingDone();
    if (completions[0]?.model !== 'mock') throw new Error(`model ${completions[0]?.model}`);
    await waitFor(() => page.$$eval('[data-testid="message-assistant"]', (els) => els.length === 1 && els[0].innerText.trim().length > 10), {
      what: 'a reply',
    });
    await waitFor(async () => (await count('.ui-toast')) === 0, { timeout: 10000, what: 'toasts to go' });
    await shots(s, SHOTS, 'composer-user');
    await axe(s, 'composer-user');
    await noSidewaysScroll(s, 'composer-user');
  });
} catch (err) {
  stopToolServer();
  fs.rmSync(tmp, { recursive: true, force: true });
  await finish(s, err);
}
stopToolServer();
fs.rmSync(tmp, { recursive: true, force: true });
await finish(s);
