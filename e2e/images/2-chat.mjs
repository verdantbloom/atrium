// Images e2e (2/2): image creation in a chat on Atrium API v1 (atrium-server spec/features/images.md rule 13,
// streaming.md §5.5) with a fake image engine. The chat model is "Painter", a custom model on `mock` without built-in
// tools: its runs are not agentic, so "Create image" makes the picture without a language-model call (IMG-27) and
// edits an attached picture (IMG-28). The composer's switch (centred chip, docked button, the note), the reply's
// images (tiles, viewer, download), the images surviving a reload, "Your images" picking them up, and a deleted image
// shown as a placeholder.
//
//   node e2e/images/2-chat.mjs http://127.0.0.1:22446
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { axe, finish, launch, noSidewaysScroll, seeder, shots, signIn, signOut, sleep, waitFor, waitPath } from '../lib.mjs';
import { enableImages, png, startEngine } from './lib/engine.mjs';

const SHOTS = process.env.ATRIUM_SHOTS || new URL('../../reports/ar-workspace', import.meta.url).pathname;
const FAILS = new URL('../../build/e2e-fail/images', import.meta.url).pathname;
const shot = (name, opts) => shots(s, SHOTS, `images-${name}`, opts);
const DESKTOP_ONLY = { sizes: [['1440', { width: 1440, height: 900 }]] };
const s = await launch(process.argv[2], { tag: 'images-chat', out: FAILS });
const { page } = s;
const engine = await startEngine();
const tmp = fs.mkdtempSync(path.join(os.tmpdir(), 'atrium-images-chat-'));
const downloads = path.join(tmp, 'downloads');
fs.mkdirSync(downloads);
const picture = path.join(tmp, 'garden.png');
fs.writeFileSync(picture, png(40, 30, [76, 195, 138]));

const INPUT = '#composer-input';
const TOGGLE = '[data-testid="images-toggle"]';
const REPLY = '[data-testid="message-assistant"]';
const count = (sel) => page.$$eval(sel, (els) => els.length);
const pressed = () => page.$eval(TOGGLE, (e) => e.getAttribute('aria-pressed'));
const loaded = (sel) => page.$$eval(sel, (els) => els.length > 0 && els.every((i) => i.complete && i.naturalWidth > 0));
const chatId = () => new URL(page.url()).pathname.split('/')[2];
const replyDone = () => waitFor(async () => (await count('[data-testid="composer-stop"]')) === 0, { timeout: 40000, what: 'the reply to finish' });

let err;
try {
  const seed = await seeder(s.BASE);
  await enableImages(seed, engine);
  await seed.call('POST', '/api/v1/models', {
    kind: 'custom',
    id: 'painter',
    name: 'Painter',
    baseModelId: 'mock',
    description: 'Draws with the image service',
    capabilities: { builtinTools: false },
  });

  await s.step('centred composer: the "Create image" chip and its note', async () => {
    await signIn(s);
    await s.goto('/?model=painter', { waitFor: INPUT });
    await waitFor(async () => /Painter/.test(await page.$eval('[data-testid="model-picker"]', (b) => b.innerText)), { what: 'Painter picked' });
    await page.waitForSelector(TOGGLE, { visible: true });
    if ((await pressed()) !== 'false') throw new Error('the switch starts on');
    if (!/Create image/.test(await page.$eval(TOGGLE, (e) => e.textContent))) throw new Error('chip label');
    await page.click(TOGGLE);
    await waitFor(async () => (await pressed()) === 'true', { what: 'the chip pressed' });
    await page.waitForSelector('[data-testid="images-note"]', { visible: true });
    if (!/turned into a picture/.test(await page.$eval('[data-testid="images-note"]', (e) => e.textContent))) throw new Error('note');
    await page.type(INPUT, 'A fox in the snow');
    await shot('composer-centred', DESKTOP_ONLY);
    await axe(s, 'centred composer with the image switch');
  });

  await s.step('IMG-27 send: the reply is the picture, made without a language-model call', async () => {
    const before = engine.requests.length;
    await page.keyboard.press('Enter');
    await waitPath(s, /^\/c\//, 20000);
    await waitFor(async () => (await count(`${REPLY} [data-testid="images-tile"]`)) >= 1, { timeout: 30000, what: 'an image in the reply' });
    await replyDone();
    await waitFor(() => loaded(`${REPLY} [data-testid="images-tile"] img`), { what: 'the reply image to load' });
    if (engine.requests.length !== before + 1 || !engine.requests.at(-1).path.endsWith('/images/generations')) throw new Error('the engine was not asked once');
    if (engine.requests.at(-1).json.prompt !== 'A fox in the snow') throw new Error(`prompt sent: ${engine.requests.at(-1).json.prompt}`);
    const thread = await seed.call('GET', `/api/v1/chats/${chatId()}/thread`);
    const reply = thread.items.find((m) => m.role === 'assistant');
    if ((reply.content || '').split('\n').length > 1) throw new Error(`reply text: ${reply.content}`);
    const images = (await seed.call('GET', '/api/v1/images?limit=5')).items;
    if (images[0].chatId !== chatId() || images[0].messageId !== reply.id) throw new Error(`image ${JSON.stringify(images[0])}`);
    // the switch stays on in the docked composer (a button now), with its note
    await page.waitForSelector(TOGGLE, { visible: true });
    if ((await pressed()) !== 'true') throw new Error('the switch did not carry over');
    await page.waitForSelector('[data-testid="images-note"]', { visible: true });
    await shot('chat-reply', { prepare: () => page.waitForSelector(`${REPLY} [data-testid="images-tile"] img`, { visible: true }) });
    await axe(s, 'reply with an image');
    await noSidewaysScroll(s, 'reply with an image');
  });

  await s.step('open the reply image in the viewer and download it', async () => {
    await page.click(`${REPLY} [data-testid="images-open"]`);
    await page.waitForSelector('[data-testid="images-viewer"]', { visible: true });
    await waitFor(() => loaded('[data-testid="images-viewer-img"]'), { what: 'the big image' });
    await sleep(300);
    await axe(s, 'viewer from a chat');
    const cdp = await page.createCDPSession();
    await cdp.send('Browser.setDownloadBehavior', { behavior: 'allow', downloadPath: downloads });
    await page.click('[data-testid="images-viewer-download"]');
    await waitFor(() => fs.readdirSync(downloads).find((f) => f.endsWith('.png') && fs.statSync(path.join(downloads, f)).size > 0), { what: 'the downloaded reply image' });
    await cdp.detach();
    await page.keyboard.press('Escape');
    await waitFor(async () => !(await page.$('[data-testid="images-viewer"]')), { what: 'the viewer to close' });
    if ((await page.evaluate(() => document.activeElement?.dataset?.testid)) !== 'images-open') throw new Error('focus did not come back');
  });

  await s.step('IMG-28 attach a picture and ask for a change: the reply is the edited picture', async () => {
    const replies = await count(REPLY);
    await (await page.$('[data-testid="composer-file-input"]')).uploadFile(picture);
    await waitFor(async () => page.$$eval('[data-testid="composer-file"]', (els) => els.length > 0 && els.every((e) => e.dataset.status === 'ready')), { timeout: 30000, what: 'the upload' });
    await waitFor(async () => /attached picture will be changed/.test(await page.$eval('[data-testid="images-note"]', (e) => e.textContent)), { what: 'the note says it edits' });
    await page.type(INPUT, 'Make the leaves golden');
    await shot('composer-edit', DESKTOP_ONLY);
    await axe(s, 'docked composer editing a picture');
    await page.keyboard.press('Enter');
    await waitFor(async () => (await count(REPLY)) === replies + 1, { what: 'a second reply' });
    await waitFor(async () => (await page.$$eval(REPLY, (els) => els.at(-1).querySelectorAll('[data-testid="images-tile"]').length)) >= 1, { timeout: 30000, what: 'the edited image' });
    await replyDone();
    const edit = engine.requests.at(-1);
    if (!edit.path.endsWith('/images/edits') || edit.imageParts.length !== 1) throw new Error(`engine request ${edit.path}`);
    const job = (await seed.call('GET', '/api/v1/image-jobs?limit=1')).items[0];
    if (job.mode !== 'edit' || job.chatId !== chatId()) throw new Error(`job ${JSON.stringify({ mode: job.mode, chatId: job.chatId })}`);
  });

  await s.step('switch it off from the note', async () => {
    await page.click('[data-testid="images-note-off"]');
    await waitFor(async () => (await pressed()) === 'false', { what: 'the switch off' });
    if (await page.$('[data-testid="images-note"]')) throw new Error('the note stayed');
    await page.click(TOGGLE);
    await waitFor(async () => (await pressed()) === 'true', { what: 'on again' });
    await page.click(TOGGLE);
    await waitFor(async () => (await pressed()) === 'false', { what: 'off again' });
  });

  await s.step('reload: the images are saved with the chat; "Your images" lists them', async () => {
    const chatPath = new URL(page.url()).pathname;
    await s.goto(chatPath, { waitFor: REPLY });
    await waitFor(async () => (await count(`${REPLY} [data-testid="images-tile"]`)) >= 2, { timeout: 20000, what: 'both reply images after a reload' });
    await waitFor(() => loaded(`${REPLY} [data-testid="images-tile"] img`), { what: 'the saved images to load' });
    await s.goto('/images', { waitFor: '[data-testid="images-yours"]' });
    await waitFor(async () => (await count('[data-testid="images-yours"] [data-testid="images-tile"]')) === 2, { what: 'the chat images in Your images' });
    await s.goto(chatPath, { waitFor: REPLY });
  });

  await s.step('a deleted image shows a placeholder in the chat', async () => {
    const chatPath = new URL(page.url()).pathname;
    const first = (await seed.call('GET', '/api/v1/images?limit=5')).items.find((i) => i.mode === 'generate');
    await seed.call('DELETE', `/api/v1/images/${first.id}`);
    s.expectHttp(404, new RegExp(`^/api/v1/files/${first.fileId}/content`), 'GET');
    await s.goto(chatPath, { waitFor: REPLY });
    await page.waitForSelector(`${REPLY} .images-tile--broken`, { visible: true, timeout: 20000 });
    await waitFor(async () => (await count(`${REPLY} [data-testid="images-tile"] img`)) === 1, { what: 'the other image still shown' });
    await axe(s, 'deleted image placeholder');
    await signOut(s);
  });
} catch (e) {
  err = e;
}
await engine.close().catch(() => {});
await finish(s, err);
