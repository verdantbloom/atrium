// message-render e2e (2/2): replies as they are written, and Python in the browser (Pyodide, features/code.md).
// Reasoning streams and folds away with its duration (RUN-18); a tool call runs live (RUN-19); with "Run code" on and
// the interpreter on Pyodide the run asks the browser to run the model's code: the user is asked first (Run, Always for
// this chat, Don't run; Settings can turn the question off), then the browser answers with the result (RUN-24,
// CODE-22); the Run button on Python blocks runs them in the browser, keeps variables between runs of a chat, shows
// errors, and stops code that runs too long.
// Needs a copy of Pyodide: scripts/pyodide.sh fetch (the test links it into the served build as /pyodide/).
import { execFileSync } from 'node:child_process';
import fs from 'node:fs';
import path from 'node:path';
import { axe, finish, launch, noSidewaysScroll, seeder, shots, signIn, waitFor } from '../lib.mjs';
import { REPO, SHOTS, importChat, replies, reply, sel, send, stampOffice, waitReplies } from '../chat-thread/lib/thread.mjs';

const BASE = process.argv[2];
const PORT = Number(new URL(BASE).port) + 2;
const s = await launch(BASE, { tag: 'message-render:live', out: SHOTS });
const { page } = s;
const answers = [];
page.on('request', (r) => {
  if (r.method() === 'POST' && /^\/api\/v1\/runs\/[^/]+\/inputs$/.test(new URL(r.url()).pathname)) answers.push(JSON.parse(r.postData() || '{}'));
});
let office;
const body = (i) => `${sel.ai}:nth-of-type(${i}) [data-testid="message-render"]`;
const last = () => page.evaluate(() => [...document.querySelectorAll('[data-testid="message-assistant"]')].length);
/**
 * Answer the code question with one of its buttons (the element's own click: the card sits under a reply that is still
 * being written, so its position can move under a mouse click), then wait for the card to close.
 */
async function decide(button) {
  await page.$eval(`[data-testid="code-confirmation"] [data-testid="${button}"]`, (b) => b.click());
  await waitFor(async () => !(await page.$('[data-testid="code-confirmation"]')), { what: 'the code question answered' });
}

try {
  // Pyodide is served from the build under test, same origin (never a CDN).
  const dist = process.env.ATRIUM_DIST || path.join(REPO, 'build/dist/js/productionExecutable');
  if (!fs.existsSync(path.join(REPO, '.tools/pyodide/current/pyodide.mjs'))) throw new Error('no Pyodide copy: run scripts/pyodide.sh fetch');
  execFileSync(path.join(REPO, 'scripts/pyodide.sh'), ['link', dist], { stdio: 'ignore' });

  const seed = await seeder(BASE);
  await seed.shareModels();
  await seed.settings('tasks', { tagsEnabled: false, followUpsEnabled: false, titleEnabled: false });
  await seed.settings('code', { execution: { enabled: true, jupyter: { timeoutSeconds: 3 } }, interpreter: { enabled: true } });
  office = await stampOffice(seed, { port: PORT, confirm: false });
  await seed.call('POST', '/api/v1/models', {
    id: 'pycoder',
    kind: 'custom',
    name: 'Py Coder',
    baseModelId: 'mock-tools',
    builtinTools: [],
    access: { everyone: 'read', grants: [] },
  });
  const ann = await seed.user({ name: 'Ann Coder' });
  await seed.call('PATCH', '/api/v1/me/settings', { memoriesEnabled: false }, ann);
  const chatWith = async (model) => (await seed.call('POST', '/api/v1/chats', { models: [model], title: `With ${model}` }, ann)).id;

  await s.step('sign in', () => signIn(s, ann));

  await s.step('RUN-18: reasoning streams, then folds away with how long it took', async () => {
    await s.goto(`/c/${await chatWith('mock-reasoner')}`, { waitFor: sel.input });
    await send(s, 'Think about the tides');
    await page.waitForSelector('[data-testid="mr-reasoning"][data-state="running"]', { visible: true });
    const label = await page.$eval('[data-testid="mr-reasoning"] .message-render-block-label', (e) => e.textContent);
    if (label !== 'Thinking…') throw new Error(`while thinking: ${label}`);
    await waitReplies(s, 1);
    const done = await page.$eval('[data-testid="mr-reasoning"]', (e) => [e.dataset.state, e.querySelector('.message-render-block-label').textContent].join('|'));
    if (!/^done\|Thought (for|it)/.test(done)) throw new Error(`after: ${done}`);
    const text = (await replies(page))[0].text;
    await s.navigating(() => page.reload({ waitUntil: 'domcontentloaded' }));
    await waitReplies(s, 1);
    if ((await replies(page))[0].text !== text) throw new Error('the reply renders differently after a reload');
    if (!(await page.$('[data-testid="mr-reasoning"]'))) throw new Error('no reasoning block after a reload');
  });

  await s.step('RUN-19: a tool call runs live and shows its input and result', async () => {
    await s.goto(`/c/${await chatWith('stamper')}`, { waitFor: sel.input });
    await send(s, 'Stamp this');
    await page.waitForSelector('[data-testid="mr-tool"]', { visible: true, timeout: 20000 });
    await waitReplies(s, 1);
    await waitFor(async () => (await page.$eval('[data-testid="mr-tool"]', (e) => e.dataset.state)) === 'succeeded', { what: 'the call succeeded' });
    await page.click('[data-testid="mr-tool"] button');
    const io = await page.$eval('[data-testid="mr-tool"] .message-render-block-body', (e) => e.innerText);
    if (!/"text"/.test(io) || !/"stamped": true/.test(io)) throw new Error(`tool body: ${io}`);
    if (office.calls.length !== 1) throw new Error('the tool server was not called');
  });

  await s.step('RUN-24/CODE-22: with "Run code" on, the model\'s code runs in the browser and its result goes back', async () => {
    await s.goto(`/c/${await chatWith('pycoder')}`, { waitFor: '[data-testid="composer-chip-CodeInterpreter"]' });
    await page.click('[data-testid="composer-chip-CodeInterpreter"]');
    await waitFor(async () => (await page.$eval('[data-testid="composer-chip-CodeInterpreter"]', (e) => e.getAttribute('aria-pressed'))) === 'true', { what: 'Run code on' });
    await send(s, 'Compute something');
    // The model's code waits for the user (security: ask before running model-written code).
    await page.waitForSelector('[data-testid="code-confirmation"]', { visible: true, timeout: 20000 });
    const code = await page.$eval('[data-testid="code-confirmation-code"]', (e) => e.textContent);
    if (code.trim() !== 'mock') throw new Error(`the card shows ${JSON.stringify(code)}`);
    if (answers.some((a) => a.codeResult)) throw new Error('the code ran before the user said so');
    await axe(s, 'code confirmation');
    fs.mkdirSync(SHOTS, { recursive: true });
    await page.screenshot({ path: path.join(SHOTS, 'code-confirmation-1440.png') });
    await decide('code-run');
    await page.waitForSelector('[data-testid="mr-run"]', { visible: true, timeout: 20000 });
    await waitReplies(s, 1, { timeout: 60000 });
    if (await page.$('[data-testid="code-confirmation"]')) throw new Error('the card stayed after Run');
    const answer = answers.find((a) => a.codeResult);
    if (!answer) throw new Error('the browser did not answer the run');
    // The mock writes `mock` as its code: Python says the name is not defined.
    if (answer.codeResult.status !== 'failed' || !/NameError/.test(answer.codeResult.stderr)) throw new Error(`answer: ${JSON.stringify(answer.codeResult)}`);
    await waitFor(async () => (await page.$eval('[data-testid="mr-run"]', (e) => e.dataset.state)) === 'failed', { what: 'the code run failed' });
    const run = await page.$eval('[data-testid="mr-run"]', (e) => e.innerText);
    if (!/in your browser/.test(run) || !/NameError/.test(run)) throw new Error(`code run: ${run}`);
    if ((await replies(page))[0].status !== 'completed') throw new Error('the reply did not go on');
  });

  await s.step('"Always for this chat" runs the model\'s later code there without asking; "Don\'t run" tells the model', async () => {
    const chatId = new URL(page.url()).pathname.split('/')[2];
    await send(s, 'Compute again');
    await page.waitForSelector('[data-testid="code-confirmation"]', { visible: true, timeout: 20000 });
    await decide('code-always');
    await waitReplies(s, 2, { timeout: 60000 });
    await waitFor(async () => ((await seed.call('GET', '/api/v1/me/settings', undefined, ann)).client.codeRuns?.chats || []).includes(chatId), { what: 'the chat is remembered' });
    // Count every card that shows up from now on: none should.
    await page.evaluate(() => {
      window.__codeCards = 0;
      new MutationObserver(() => {
        if (document.querySelector('[data-testid="code-confirmation"]')) window.__codeCards++;
      }).observe(document.body, { childList: true, subtree: true });
    });
    const before = answers.filter((a) => a.codeResult).length;
    await send(s, 'And once more');
    await waitReplies(s, 3, { timeout: 60000 });
    if (answers.filter((a) => a.codeResult).length !== before + 1) throw new Error('the third code did not run');
    if ((await page.evaluate(() => window.__codeCards)) !== 0) throw new Error('asked again in an allowed chat');
    // Another chat asks again; Don't run answers the run with the user's refusal.
    await s.goto(`/c/${await chatWith('pycoder')}`, { waitFor: '[data-testid="composer-chip-CodeInterpreter"]' });
    await page.click('[data-testid="composer-chip-CodeInterpreter"]');
    await waitFor(async () => (await page.$eval('[data-testid="composer-chip-CodeInterpreter"]', (e) => e.getAttribute('aria-pressed'))) === 'true', { what: 'Run code on' });
    await send(s, 'Compute elsewhere');
    await page.waitForSelector('[data-testid="code-confirmation"]', { visible: true, timeout: 20000 });
    await decide('code-dont-run');
    await waitReplies(s, 1, { timeout: 60000 });
    const refused = answers.filter((a) => a.codeResult).at(-1).codeResult;
    if (refused.status !== 'failed' || !/chose not to run/.test(refused.stderr)) throw new Error(`refusal: ${JSON.stringify(refused)}`);
  });

  await s.step('Settings › General: the question can be turned off', async () => {
    await s.goto('/settings/general', { waitFor: '[data-testid="settings-general-chat"]' });
    const toggle = 'button[role="switch"][aria-label="Ask before running the model\'s code"]';
    await page.waitForSelector(toggle);
    if ((await page.$eval(toggle, (e) => e.getAttribute('aria-checked'))) !== 'true') throw new Error('asking is not the default');
    await page.waitForSelector('[data-testid="settings-code-forget"]', { visible: true });
    await page.click(toggle);
    await waitFor(async () => (await seed.call('GET', '/api/v1/me/settings', undefined, ann)).client.codeRuns?.policy === 'always', { what: 'saved' });
    await page.click(toggle);
    await waitFor(async () => (await seed.call('GET', '/api/v1/me/settings', undefined, ann)).client.codeRuns?.policy === 'ask', { what: 'saved again' });
    await s.idle();
  });

  await s.step('the Run button runs Python blocks in the browser; variables stay; errors and endless loops', async () => {
    const md = [
      'Try these:',
      '',
      '```python\nx = 6 * 7\nprint("hi")\nx\n```',
      '',
      '```python\nprint(x + 1)\n```',
      '',
      '```python\n1 / 0\n```',
      '',
      '```python\nwhile True:\n    pass\n```',
      '',
      '```js\nconsole.log("not Python")\n```',
    ].join('\n');
    const id = await importChat(seed, ann, { title: 'Snippets', turns: [['Give me snippets', reply({ content: md, parts: [{ type: 'text', text: md }] })]] });
    await s.goto(`/c/${id}`, { waitFor: '[data-testid="mr-code-run"]' });
    const runs = await page.$$('[data-testid="mr-code-run"]');
    if (runs.length !== 4) throw new Error(`${runs.length} Run buttons (Python blocks only)`);
    const out = (i) => page.$$eval('[data-testid="mr-code"]', (els, n) => els[n].querySelector('[data-testid="mr-code-output"]')?.innerText || '', i);
    const state = (i) => page.$$eval('[data-testid="mr-code"]', (els, n) => els[n].querySelector('[data-testid="mr-code-output"]')?.dataset.state || '', i);
    const run = async (i) => {
      await page.$$eval('[data-testid="mr-code-run"]', (els, n) => els[n].click(), i);
    };
    await run(0);
    await waitFor(async () => (await state(0)) === 'ok', { what: 'the first block ran', timeout: 60000 });
    const first = await out(0);
    if (!/hi/.test(first) || !/42/.test(first)) throw new Error(`first block: ${first}`);
    await run(1);
    await waitFor(async () => (await state(1)) === 'ok', { what: 'the second block ran' });
    if (!/43/.test(await out(1))) throw new Error(`variables are not kept: ${await out(1)}`);
    await run(2);
    await waitFor(async () => (await state(2)) === 'error', { what: 'the error' });
    if (!/ZeroDivisionError/.test(await out(2))) throw new Error(`error output: ${await out(2)}`);
    await shots(s, SHOTS, 'code-run', {
      prepare: async (size) => {
        if (size === '390') {
          // The phone viewport reloaded the page: run the first block again there.
          await page.waitForSelector('[data-testid="mr-code-run"]', { visible: true });
          await run(0);
          await waitFor(async () => (await state(0)) === 'ok', { what: 'ran on the phone', timeout: 60000 });
        }
        await page.$eval('[data-testid="mr-code"]', (e) => e.scrollIntoView());
      },
    });
    await s.goto(`/c/${id}`, { waitFor: '[data-testid="mr-code-run"]' });
    await axe(s, 'code-run');
    await noSidewaysScroll(s, 'code-run');
    // An endless loop is stopped at the limit (3 s here); the next run starts a fresh Python.
    await run(3);
    await waitFor(async () => (await state(3)) === 'timeout', { what: 'stopped at the time limit', timeout: 60000 });
    if (!/ran too long/.test(await out(3))) throw new Error(`timeout output: ${await out(3)}`);
    await run(0);
    await waitFor(async () => (await state(0)) === 'ok', { what: 'a fresh Python after the timeout', timeout: 60000 });
    if (!/42/.test(await out(0))) throw new Error(`after the timeout: ${await out(0)}`);
  });

  await finish(s);
} catch (err) {
  await finish(s, err);
}
