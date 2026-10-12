// Images e2e, part 2: image creation in a chat, against the real backend, the mock LLM and the fake image service.
// The composer's toggle (centred chip, docked button, the note above the box), a reply with generated images (tiles,
// viewer, download), editing an attached picture, the images surviving a reload, and "Your images" picking them up.
//
// The chat model is "Painter": the mock model with legacy function calling, where the server creates the image
// before the reply (with native function calling the model would have to call the tool itself).
//
//   node e2e/images/2-chat.mjs http://127.0.0.1:21350
// Screenshots go to $ATRIUM_SHOTS (default reports/atrium-images).
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { api, apiToken, axe, finish, launch, noSidewaysScroll, signIn, signOut, sleep, waitFor, waitPath } from '../lib.mjs';
import { SHOTS, disableImages, enableImages, imagesLoaded, png, shots, startFake } from './lib/setup.mjs';

const base = process.argv[2];
const s = await launch(base, { tag: 'images-chat', out: SHOTS });
const { page } = s;

const fake = await startFake(base);
const token = await apiToken(base);
const tmp = fs.mkdtempSync(path.join(os.tmpdir(), 'atrium-images-chat-'));
const downloads = path.join(tmp, 'downloads');
fs.mkdirSync(downloads);
const picture = path.join(tmp, 'garden.png');
fs.writeFileSync(picture, png(40, 30, [76, 195, 138]));

const MODEL = `painter-${Date.now().toString(36)}`;
const INPUT = '#composer-input';
const TOGGLE = '[data-testid="images-toggle"]';
const REPLY = '[data-testid="message-assistant"]';
const count = (sel) => page.$$eval(sel, (els) => els.length);
const pressed = () => page.$eval(TOGGLE, (e) => e.getAttribute('aria-pressed'));

// The completion requests the page sends (to check the feature flag).
const completions = [];
page.on('request', (r) => {
  if (r.method() === 'POST' && new URL(r.url()).pathname === '/api/chat/completions') completions.push(JSON.parse(r.postData() || '{}'));
});

const streamingDone = () =>
  waitFor(async () => (await count('[data-testid="composer-stop"]')) === 0 && (await count('[data-testid="composer-send"]')) === 1, {
    timeout: 40000,
    what: 'the reply to finish',
  });

async function cleanup() {
  await api(base, token, 'DELETE', `/api/v1/models/model/delete?id=${encodeURIComponent(MODEL)}`).catch(() => {});
  await disableImages(base, token).catch(() => {});
  fake.stop();
}

try {
  await s.step('set up: images on, a model that creates images before replying', async () => {
    await enableImages(base, token, fake.url);
    await api(base, token, 'POST', '/api/v1/models/create', {
      id: MODEL,
      base_model_id: 'mock',
      name: 'Painter',
      meta: { description: 'Draws with the image service' },
      params: { function_calling: 'legacy' },
    });
    await signIn(s);
  });

  await s.step('centred composer: the image chip and its note', async () => {
    await s.goto('/', { waitFor: INPUT });
    // The top bar's model menu (chat-thread's), or the composer's searchable picker where that one is in use.
    await page.click('[data-testid="model-picker"]');
    const option = `[data-testid="model-option-${MODEL}"]`;
    await page.waitForSelector(`${option}, [data-testid="model-panel"]`, { visible: true });
    if (await page.$(option)) {
      await page.click(option);
    } else {
      await waitFor(() => page.evaluate(() => document.activeElement?.id === 'composer-models-q'), { what: 'focus in the model search' });
      await page.keyboard.type('Painter');
      await page.keyboard.press('Enter');
    }
    await waitFor(async () => /Painter/.test(await page.$eval('[data-testid="model-picker"]', (b) => b.innerText)), { what: 'Painter picked' });
    await page.waitForSelector(TOGGLE, { visible: true });
    if ((await pressed()) !== 'false') throw new Error('the toggle starts on');
    if (!/Create image/.test(await page.$eval(TOGGLE, (e) => e.textContent))) throw new Error('chip label');
    await page.click(TOGGLE);
    await waitFor(async () => (await pressed()) === 'true', { what: 'the chip pressed' });
    await page.waitForSelector('[data-testid="images-note"]', { visible: true });
    const note = await page.$eval('[data-testid="images-note"]', (e) => e.textContent);
    if (!/turned into an image/.test(note)) throw new Error(`note: ${note}`);
    await page.type(INPUT, 'A fox in the snow');
    await shots(s, 'composer-centred');
    await axe(s, 'centred composer with the image toggle');
  });

  await s.step('send: the reply shows the generated image', async () => {
    await page.keyboard.press('Enter');
    await waitPath(s, /^\/c\//, 20000);
    await waitFor(async () => (await count(`${REPLY} [data-testid="images-tile"]`)) >= 1, { timeout: 30000, what: 'an image in the reply' });
    await streamingDone();
    await waitFor(() => imagesLoaded(page, `${REPLY} [data-testid="images-tile"] img`), { what: 'the reply image to load' });
    const body = completions.at(-1);
    if (body?.features?.image_generation !== true) throw new Error(`features sent: ${JSON.stringify(body?.features)}`);
    // The toggle stays on in the docked composer (a button now), with its note.
    await page.waitForSelector(TOGGLE, { visible: true });
    if ((await pressed()) !== 'true') throw new Error('the toggle did not carry over');
    await page.waitForSelector('[data-testid="images-note"]', { visible: true });
    const note = await page.$eval('[data-testid="images-note"]', (e) => e.textContent);
    if (!/change the last one here/.test(note)) throw new Error(`note with images in the chat: ${note}`);
    await shots(s, 'chat-reply');
    await axe(s, 'reply with an image');
    await noSidewaysScroll(s, 'reply with an image', [320, 390, 768, 1440]);
  });

  await s.step('open the reply image in the viewer and download it', async () => {
    await page.click(`${REPLY} [data-testid="images-open"]`);
    await page.waitForSelector('[data-testid="images-viewer"]', { visible: true });
    await waitFor(() => imagesLoaded(page, '[data-testid="images-viewer-img"]'), { what: 'the big image' });
    await sleep(300);
    await shots(s, 'chat-viewer');
    await axe(s, 'viewer from a chat');
    const cdp = await page.createCDPSession();
    await cdp.send('Browser.setDownloadBehavior', { behavior: 'allow', downloadPath: downloads });
    await page.click('[data-testid="images-viewer-download"]');
    const file = path.join(downloads, 'atrium-image.png');
    await waitFor(() => fs.existsSync(file) && fs.statSync(file).size > 0, { what: 'the downloaded reply image' });
    await cdp.detach();
    await page.keyboard.press('Escape');
    await waitFor(async () => !(await page.$('[data-testid="images-viewer"]')), { what: 'the viewer to close' });
    const focus = await page.evaluate(() => document.activeElement?.dataset?.testid);
    if (focus !== 'images-open') throw new Error(`focus went to ${focus}`);
  });

  await s.step('attach a picture and ask for a change', async () => {
    const replies = await count(REPLY);
    const input = await page.$('[data-testid="composer-file-input"]');
    await input.uploadFile(picture);
    await waitFor(async () => (await page.$$eval('[data-testid="composer-file"]', (els) => els.length > 0 && els.every((e) => e.dataset.status === 'ready'))), {
      timeout: 30000,
      what: 'the upload',
    });
    await waitFor(async () => /attached image will be changed/.test(await page.$eval('[data-testid="images-note"]', (e) => e.textContent)), {
      what: 'the note to say the picture will be edited',
    });
    await page.type(INPUT, 'Make the leaves golden');
    await shots(s, 'composer-edit');
    await axe(s, 'docked composer editing a picture');
    await page.keyboard.press('Enter');
    await waitFor(async () => (await count(REPLY)) === replies + 1, { what: 'a second reply' });
    await waitFor(async () => (await page.$$eval(REPLY, (els) => els.at(-1).querySelectorAll('[data-testid="images-tile"]').length)) >= 1, {
      timeout: 30000,
      what: 'the edited image in the reply',
    });
    await streamingDone();
    const body = completions.at(-1);
    if (body?.features?.image_generation !== true) throw new Error('the edit was sent without the image flag');
    if (!(body?.messages || []).some((m) => Array.isArray(m.files) || Array.isArray(m.content))) {
      // the picture travels as a file on the user message (the server turns it into image parts)
      if (!JSON.stringify(body).includes('/api/v1/files/')) throw new Error('the picture was not sent');
    }
  });

  await s.step('switch the toggle off from the note', async () => {
    await page.click('[data-testid="images-note-off"]');
    await waitFor(async () => (await pressed()) === 'false', { what: 'the toggle off' });
    if (await page.$('[data-testid="images-note"]')) throw new Error('the note stayed');
    await page.click(TOGGLE);
    await waitFor(async () => (await pressed()) === 'true', { what: 'the toggle on again' });
    await page.click(TOGGLE);
    await waitFor(async () => (await pressed()) === 'false', { what: 'the toggle off again' });
  });

  await s.step('reload: the images are saved with the chat', async () => {
    const chatPath = new URL(page.url()).pathname;
    await s.goto(chatPath, { waitFor: REPLY });
    await waitFor(async () => (await count(`${REPLY} [data-testid="images-tile"]`)) >= 2, { timeout: 20000, what: 'both reply images after a reload' });
    await waitFor(() => imagesLoaded(page, `${REPLY} [data-testid="images-tile"] img`), { what: 'the saved images to load' });
  });

  await s.step('"Your images" lists the images made in the chat', async () => {
    await s.goto('/images', { waitFor: '[data-testid="images-yours"]' });
    await waitFor(async () => (await count('[data-testid="images-yours"] [data-testid="images-tile"]')) >= 2, { what: 'the chat images in Your images' });
    await signOut(s);
  });
} catch (err) {
  await cleanup();
  await finish(s, err);
}
await cleanup();
await finish(s);
