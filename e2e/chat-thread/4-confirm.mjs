// chat-thread e2e (4/5): the run asks the user (spec/streaming.md §7, RUN-22). A local OpenAPI tool server that asks
// before every call (`confirmTools: all`) and a model that has only its tool: Allow runs the call, Deny does not and the
// reply goes on, a reload while the run waits shows the question again (`pendingInputs`). Also what a run skipped
// (`message.warning`, RUN-28: an image for a model without vision).
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { axe, finish, launch, noSidewaysScroll, seeder, shots, signIn, waitFor } from '../lib.mjs';
import { SHOTS, replies, sel, send, stampOffice, waitReplies } from './lib/thread.mjs';

const PORT = Number(new URL(process.argv[2]).port) + 2;
const s = await launch(process.argv[2], { tag: 'chat-thread:confirm', out: SHOTS });
const { page } = s;
const answers = [];
page.on('request', (r) => {
  if (r.method() === 'POST' && /^\/api\/v1\/runs\/[^/]+\/inputs$/.test(new URL(r.url()).pathname)) answers.push(JSON.parse(r.postData() || '{}'));
});
let office;

/** The tool call block's state (`pending_approval`, `succeeded`, `denied`, ...) and header of the last reply. */
const toolState = () =>
  page.evaluate(() => {
    const all = document.querySelectorAll('[data-testid="message-assistant"] [data-testid="mr-tool"]');
    const el = all[all.length - 1];
    return el ? { state: el.dataset.state, label: el.querySelector('.message-render-block-label').textContent.trim() } : null;
  });

try {
  const seed = await seeder(s.BASE);
  await seed.shareModels();
  await seed.settings('tasks', { tagsEnabled: false, followUpsEnabled: false });
  office = await stampOffice(seed, { port: PORT, confirm: true });
  const ann = await seed.user({ name: 'Ann Approver' });
  const chat = await seed.call('POST', '/api/v1/chats', { models: ['stamper'], title: 'Stamps' }, ann);

  await s.step('sign in and open a chat with the Stamper model', async () => {
    await signIn(s, ann);
    await s.goto(`/c/${chat.id}`, { waitFor: sel.input });
    await waitFor(async () => /Stamper/.test(await page.$eval('[data-testid="model-picker"]', (e) => e.innerText)), { what: 'Stamper chosen' });
  });

  await s.step('RUN-22: the run waits for approval; Allow (for the rest of the reply) runs the tool', async () => {
    await send(s, 'Stamp my letter');
    await page.waitForSelector('[data-testid="tool-confirmation"]', { visible: true, timeout: 20000 });
    const prompt = await page.$eval('[data-testid="tool-confirmation"]', (e) => e.innerText);
    if (!/Allow Stamp office: Stamp a document\?/.test(prompt)) throw new Error(`prompt: ${prompt}`);
    if (!/"text"/.test(prompt)) throw new Error('the arguments are not shown');
    await waitFor(async () => (await toolState())?.state === 'pending_approval', { what: 'the tool call waits for approval' });
    const t = await toolState();
    if (!/waiting for your approval/.test(t.label)) throw new Error(`tool block: ${JSON.stringify(t)}`);
    const label = await page.$$eval('[data-testid="message-state"]', (els) => els.map((e) => e.textContent.trim()));
    if (!label.includes('waiting for you')) throw new Error(`state: ${label}`);
    if (office.calls.length) throw new Error('the tool ran before it was allowed');
    await shots(s, SHOTS, 'tool-confirmation', { prepare: () => page.waitForSelector('[data-testid="tool-confirmation"]', { visible: true }) });
    await axe(s, 'tool-confirmation');
    await noSidewaysScroll(s, 'tool-confirmation');
    await s.idle();
    await page.waitForSelector('[data-testid="tool-confirmation"] [role="switch"]', { visible: true });
    await page.click('[data-testid="tool-confirmation"] .ui-toggle input, [data-testid="tool-confirmation"] [role="switch"]');
    await page.click('[data-testid="tool-allow"]');
    await waitFor(async () => !(await page.$('[data-testid="tool-confirmation"]')), { what: 'the question answered' });
    await waitReplies(s, 1);
    await waitFor(async () => (await toolState())?.state === 'succeeded', { what: 'the tool call succeeded' });
    const done = await toolState();
    if (done?.state !== 'succeeded' || done.label !== 'Used Stamp office: Stamp a document') throw new Error(`after allow: ${JSON.stringify(done)}`);
    if (office.calls.length !== 1) throw new Error(`the tool ran ${office.calls.length} times`);
    const a = answers.at(-1);
    if (a.decision !== 'approve' || a.alwaysAllow !== true) throw new Error(`answer sent: ${JSON.stringify(a)}`);
  });

  await s.step('RUN-22: Deny keeps the tool from running and the reply goes on', async () => {
    await send(s, 'Stamp another one');
    await page.waitForSelector('[data-testid="tool-confirmation"]', { visible: true, timeout: 20000 });
    await page.click('[data-testid="tool-deny"]');
    await waitReplies(s, 2);
    await waitFor(async () => (await toolState())?.state === 'denied', { what: 'the tool call denied' });
    const t = await toolState();
    if (t?.state !== 'denied' || !/was declined/.test(t.label)) throw new Error(`after deny: ${JSON.stringify(t)}`);
    if (office.calls.length !== 1) throw new Error('a denied tool ran');
    if ((await replies(page))[1].status !== 'completed') throw new Error('the reply did not go on');
    if (answers.at(-1).decision !== 'deny') throw new Error(`answer sent: ${JSON.stringify(answers.at(-1))}`);
  });

  await s.step('a reload while the run waits shows the question again', async () => {
    await send(s, 'One more stamp');
    await page.waitForSelector('[data-testid="tool-confirmation"]', { visible: true, timeout: 20000 });
    await s.navigating(() => page.reload({ waitUntil: 'domcontentloaded' }));
    await page.waitForSelector('[data-testid="tool-confirmation"]', { visible: true, timeout: 20000 });
    await page.waitForSelector(sel.stop, { visible: true });
    await page.click('[data-testid="tool-allow"]');
    await waitReplies(s, 3);
    if (office.calls.length !== 2) throw new Error(`the tool ran ${office.calls.length} times in all`);
  });

  await s.step('RUN-28: what the run skipped is shown under the reply (an image for a model without vision)', async () => {
    await seed.call('PATCH', '/api/v1/models/mock', { capabilities: { vision: false } });
    const other = await seed.call('POST', '/api/v1/chats', { models: ['mock'], title: 'Photos' }, ann);
    await s.goto(`/c/${other.id}`, { waitFor: sel.input });
    const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'atrium-e2e-img-'));
    const png = path.join(dir, 'dot.png');
    fs.writeFileSync(png, Buffer.from('iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNk+M9QDwADhgGAWjR9awAAAABJRU5ErkJggg==', 'base64'));
    const input = await page.$('[data-testid="composer-file-input"]');
    await input.uploadFile(png);
    await page.waitForSelector('[data-testid="composer-file"][data-status="ready"]', { visible: true, timeout: 15000 });
    await page.waitForSelector('[data-testid="composer-warning"]', { visible: true });
    const warn = await page.$eval('[data-testid="composer-warning"]', (e) => e.textContent);
    if (!/can't see images/.test(warn)) throw new Error(`composer warning: ${warn}`);
    await send(s, 'What is in this picture?');
    await waitReplies(s, 1);
    await page.waitForSelector('[data-testid="message-warnings"] [data-code="models.no_vision"]', { visible: true });
    await page.waitForSelector(`${sel.user} [data-testid="message-attachment"]`, { visible: true });
    fs.rmSync(dir, { recursive: true, force: true });
  });

  await finish(s);
} catch (err) {
  await finish(s, err);
} finally {
  await office?.close();
}
