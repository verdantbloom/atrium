// Images e2e, part 1: the /images page against the real backend and the harness's fake image service.
// Image creation switched off, creating pictures, the viewer (arrows, Escape), download, copy to the clipboard,
// editing an uploaded picture and one of your images, server errors, deleting, and a user without the permission.
//
//   node e2e/images/1-page.mjs http://127.0.0.1:21350
// Screenshots go to $ATRIUM_SHOTS (default reports/atrium-images).
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { api, apiToken, axe, finish, launch, noSidewaysScroll, signIn, signOut, sleep, waitFor } from '../lib.mjs';
import { SHOTS, disableImages, enableImages, imagesLoaded, png, shots, startFake } from './lib/setup.mjs';

const base = process.argv[2];
const s = await launch(base, { tag: 'images-page', out: SHOTS });
const { page } = s;
const origin = new URL(base).origin;

const fake = await startFake(base);
const token = await apiToken(base);
const tmp = fs.mkdtempSync(path.join(os.tmpdir(), 'atrium-images-'));
const downloads = path.join(tmp, 'downloads');
fs.mkdirSync(downloads);
const upload = path.join(tmp, 'harbour.png');
fs.writeFileSync(upload, png(48, 32));

const stamp = Date.now().toString(36);
const ROBIN = { name: 'Robin Painter', email: `robin.images.${stamp}@atrium.test`, password: 'robin-images-1' };
let defaults = null;

const YOURS = '[data-testid="images-yours"] [data-testid="images-tile"]';
const LATEST = '[data-testid="images-latest"] [data-testid="images-tile"]';
const count = (sel) => page.$$eval(sel, (els) => els.length);
const viewerTitle = () => page.$eval('[data-testid="images-viewer"] .ui-modal-title', (e) => e.textContent);

/** Pick an option of the `<select>` labelled `label`. */
async function choose(label, value) {
  const id = await page.evaluate((text) => [...document.querySelectorAll('label')].find((l) => l.textContent.trim() === text)?.htmlFor, label);
  if (!id) throw new Error(`no field labelled ${label}`);
  await page.select(`[id="${id}"]`, value);
}

async function typeInto(sel, value) {
  await page.focus(sel);
  await page.keyboard.down('Control');
  await page.keyboard.press('KeyA');
  await page.keyboard.up('Control');
  await page.keyboard.press('Backspace');
  await page.type(sel, value);
}

async function toast(re) {
  await waitFor(async () => (await page.$$eval('[data-testid="toast"]', (els) => els.map((e) => e.textContent))).some((t) => re.test(t)), {
    what: `a toast ${re}`,
  });
}

async function cleanup() {
  if (defaults) await api(base, token, 'POST', '/api/v1/users/default/permissions', defaults).catch(() => {});
  defaults = null;
  await disableImages(base, token).catch(() => {});
  fake.stop();
}

try {
  await s.step('image creation off: the page says so and the composer has no toggle', async () => {
    await disableImages(base, token);
    await signIn(s);
    await s.goto('/images', { waitFor: '[data-testid="images-off"]' });
    const body = await page.$eval('[data-testid="images-off"]', (e) => e.textContent);
    if (!/Image creation is off/.test(body) || !/admin settings/.test(body)) throw new Error(`off state: ${body}`);
    if (await page.$('#images-prompt')) throw new Error('the form shows while image creation is off');
    await shots(s, 'off');
    await axe(s, 'images off');
    await s.goto('/', { waitFor: '#composer-input' });
    await sleep(300);
    if (await page.$('[data-testid="images-toggle"]')) throw new Error('the composer offers images while they are off');
  });

  await s.step('switch image creation on (as an admin would)', async () => {
    await enableImages(base, token, fake.url);
  });

  await s.step('create two images', async () => {
    await s.goto('/images', { waitFor: '#images-prompt' });
    await waitFor(async () => /OpenAI · dall-e-2 · 512x512/.test((await page.$eval('[data-testid="images-engine"]', (e) => e.textContent).catch(() => '')) || ''), {
      what: 'the engine line for admins',
    });
    await page.waitForSelector('[data-testid="images-yours"]');
    await waitFor(async () => !(await page.$('[data-testid="images-yours"] .ui-skeleton')), { what: 'your images loaded' });
    const before = await count(YOURS);
    if (before === 0 && !/No images yet/.test(await page.$eval('[data-testid="images-yours"]', (e) => e.textContent))) {
      throw new Error('no empty state');
    }
    // Nothing typed: we say what's missing (no request).
    await page.click('[data-testid="images-submit"]');
    await waitFor(async () => /Describe the image first/.test(await page.$eval('[data-testid="images-form"]', (e) => e.textContent)), {
      what: 'the empty-prompt hint',
    });
    await page.type('#images-prompt', 'A lighthouse at dusk');
    await choose('How many', '2');
    await page.click('[data-testid="images-submit"]');
    await waitFor(async () => (await count(LATEST)) === 2, { timeout: 30000, what: 'two new images' });
    await waitFor(() => imagesLoaded(page, `${LATEST} img`), { what: 'the new images to load' });
    await waitFor(async () => (await count(YOURS)) === before + 2, { what: 'your images to grow by two' });
    const prompts = await page.$$eval(`${LATEST} .images-tile-prompt`, (els) => els.map((e) => e.textContent));
    if (!prompts.every((p) => p === 'A lighthouse at dusk')) throw new Error(`prompts ${prompts}`);
    const yoursPrompt = await page.$eval(`${YOURS} .images-tile-prompt`, (e) => e.textContent);
    if (yoursPrompt !== 'A lighthouse at dusk') throw new Error(`your images show "${yoursPrompt}"`);
    await shots(s, 'create');
    await axe(s, 'images page');
    await noSidewaysScroll(s, 'images page', [320, 390, 768, 1024, 1440]);
  });

  await s.step('viewer: open, arrows, Escape returns focus', async () => {
    await page.click(`${LATEST} [data-testid="images-open"]`);
    await page.waitForSelector('[data-testid="images-viewer"]', { visible: true });
    await waitFor(() => imagesLoaded(page, '[data-testid="images-viewer-img"]'), { what: 'the big image' });
    if ((await viewerTitle()) !== 'Image 1 of 2') throw new Error(`title ${await viewerTitle()}`);
    await page.keyboard.press('ArrowRight');
    await waitFor(async () => (await viewerTitle()) === 'Image 2 of 2', { what: 'ArrowRight to the second image' });
    await page.click('[data-testid="images-viewer-next"]');
    await waitFor(async () => (await viewerTitle()) === 'Image 1 of 2', { what: 'next wraps around' });
    await page.keyboard.press('ArrowLeft');
    await waitFor(async () => (await viewerTitle()) === 'Image 2 of 2', { what: 'ArrowLeft wraps around' });
    const caption = await page.$eval('.images-viewer-caption', (e) => e.textContent);
    if (caption !== 'A lighthouse at dusk') throw new Error(`caption ${caption}`);
    await sleep(300);
    await shots(s, 'viewer');
    await axe(s, 'viewer');
    await noSidewaysScroll(s, 'viewer', [320, 390, 1440]);
    await page.keyboard.press('Escape');
    await waitFor(async () => !(await page.$('[data-testid="images-viewer"]')), { what: 'the viewer to close' });
    const focus = await page.evaluate(() => document.activeElement?.dataset?.testid);
    if (focus !== 'images-open') throw new Error(`focus went to ${focus}`);
  });

  await s.step('download a picture', async () => {
    const cdp = await page.createCDPSession();
    await cdp.send('Browser.setDownloadBehavior', { behavior: 'allow', downloadPath: downloads });
    await page.click(`${LATEST} [data-testid="images-download"]`);
    const file = path.join(downloads, 'atrium-a-lighthouse-at-dusk.png');
    await waitFor(() => fs.existsSync(file) && fs.statSync(file).size > 0, { what: 'the downloaded file' });
    const head = fs.readFileSync(file).subarray(0, 8);
    if (!head.equals(Buffer.from([137, 80, 78, 71, 13, 10, 26, 10]))) throw new Error('the download is not a PNG');
    // From the viewer too (second image: "-2").
    await page.click(`${LATEST}:nth-of-type(1) [data-testid="images-open"]`);
    const tiles = await page.$$(`${LATEST} [data-testid="images-open"]`);
    await page.keyboard.press('Escape');
    await waitFor(async () => !(await page.$('[data-testid="images-viewer"]')), { what: 'the viewer to close' });
    await tiles[1].click();
    await page.waitForSelector('[data-testid="images-viewer"]', { visible: true });
    await page.click('[data-testid="images-viewer-download"]');
    const second = path.join(downloads, 'atrium-a-lighthouse-at-dusk-2.png');
    await waitFor(() => fs.existsSync(second) && fs.statSync(second).size > 0, { what: 'the second download' });
    await page.keyboard.press('Escape');
    await cdp.detach();
  });

  await s.step('copy a picture to the clipboard', async () => {
    await s.browser.defaultBrowserContext().overridePermissions(origin, ['clipboard-read', 'clipboard-write', 'clipboard-sanitized-write']);
    await page.bringToFront();
    await page.click(`${LATEST} [data-testid="images-copy"]`);
    await toast(/Image copied/);
    const types = await page.evaluate(async () => (await navigator.clipboard.read()).flatMap((i) => i.types));
    if (!types.includes('image/png')) throw new Error(`clipboard holds ${types}`);
  });

  await s.step('edit an uploaded picture', async () => {
    await page.click('#images-tab-edit');
    await page.waitForSelector('#images-edit-prompt', { visible: true });
    if ((await page.evaluate(() => document.activeElement?.id)) !== 'images-tab-edit') throw new Error('tab focus');
    const before = await count(YOURS);
    // Applying without a picture says what's missing.
    await page.type('#images-edit-prompt', 'Make the sea stormy');
    await page.click('[data-testid="images-submit"]');
    await waitFor(async () => /Choose the image to change first/.test(await page.$eval('[data-testid="images-form"]', (e) => e.textContent)), {
      what: 'the missing-image hint',
    });
    const input = await page.$('[data-testid="images-file-input"]');
    await input.uploadFile(upload);
    await waitFor(() => imagesLoaded(page, '.images-source-img'), { what: 'the chosen picture' });
    if ((await page.$eval('.images-source-name', (e) => e.textContent)) !== 'harbour.png') throw new Error('file name');
    await page.click('[data-testid="images-submit"]');
    await waitFor(async () => (await count(LATEST)) === 1, { timeout: 30000, what: 'the edited image' });
    await waitFor(() => imagesLoaded(page, `${LATEST} img`), { what: 'the edited image to load' });
    await waitFor(async () => (await count(YOURS)) === before + 1, { what: 'your images to grow by one' });
    await shots(s, 'edit');
    await axe(s, 'edit');
  });

  await s.step('edit one of your images', async () => {
    await page.click('#images-tab-create');
    await page.waitForSelector('#images-prompt');
    await page.click(`${YOURS} [data-testid="images-edit"]`);
    await page.waitForSelector('#images-edit-prompt', { visible: true });
    const src = await page.$eval('.images-source-img', (e) => e.getAttribute('src'));
    if (!/^\/api\/v1\/files\/[^/]+\/content$/.test(src)) throw new Error(`source ${src}`);
    await typeInto('#images-edit-prompt', 'Add a small boat');
    await page.click('[data-testid="images-submit"]');
    await waitFor(async () => (await page.$$eval(`${LATEST} .images-tile-prompt`, (els) => els.map((e) => e.textContent))).includes('Add a small boat'), {
      timeout: 30000,
      what: 'the edit of a stored image',
    });
    await page.click('[data-testid="images-source-clear"]');
    await page.waitForSelector('[data-testid="images-source-pick"]');
  });

  await s.step('a failing image service is explained', async () => {
    s.expectHttp(400, /^\/api\/v1\/images\/generations$/, 'POST');
    await page.click('#images-tab-create');
    await typeInto('#images-prompt', 'fail400 on purpose');
    await choose('How many', '1');
    await page.click('[data-testid="images-submit"]');
    await waitFor(async () => /The image service answered: Bad Request/.test((await page.$eval('[data-testid="images-form"] [role="alert"]', (e) => e.textContent).catch(() => '')) || ''), {
      timeout: 30000,
      what: 'the error notice',
    });
    await shots(s, 'error');
  });

  await s.step('delete an image', async () => {
    const before = await count(YOURS);
    const tiles = await page.$$(`${YOURS} [data-testid="images-delete"]`);
    await tiles[tiles.length - 1].click();
    await page.waitForSelector('[data-testid="confirm-dialog-confirm"]', { visible: true });
    await sleep(250);
    await axe(s, 'delete confirm');
    await page.click('[data-testid="confirm-dialog-confirm"]');
    await waitFor(async () => (await count(YOURS)) === before - 1, { what: 'one image fewer' });
    await toast(/Image deleted/);
  });

  await s.step('a user without the permission sees why, and gets it back', async () => {
    await api(base, token, 'POST', '/api/v1/auths/add', { ...ROBIN, role: 'user' });
    defaults = await api(base, token, 'GET', '/api/v1/users/default/permissions');
    await api(base, token, 'POST', '/api/v1/users/default/permissions', { ...defaults, features: { ...defaults.features, image_generation: false } });
    await signOut(s);
    await signIn(s, ROBIN);
    await s.goto('/images', { waitFor: '[data-testid="images-page"]' });
    await waitFor(async () => /You can't create images/.test(await page.$eval('[data-testid="images-page"]', (e) => e.textContent)), {
      what: 'the no-permission state',
    });
    if (await page.$('[data-testid="images-engine"]')) throw new Error('a user sees the admin engine line');
    await shots(s, 'no-permission');
    await axe(s, 'no permission');
    await s.goto('/', { waitFor: '#composer-input' });
    await sleep(300);
    if (await page.$('[data-testid="images-toggle"]')) throw new Error('the composer offers images without the permission');

    await api(base, token, 'POST', '/api/v1/users/default/permissions', defaults);
    defaults = null;
    await s.goto('/images', { waitFor: '#images-prompt' });
    await waitFor(async () => !(await page.$('[data-testid="images-yours"] .ui-skeleton')), { what: 'your images loaded' });
    if ((await count(YOURS)) !== 0) throw new Error("Robin sees someone else's images");
    await page.type('#images-prompt', 'A red kite');
    await page.click('[data-testid="images-submit"]');
    await waitFor(async () => (await count(LATEST)) === 1, { timeout: 30000, what: "Robin's image" });
    await waitFor(async () => (await count(YOURS)) === 1, { what: "Robin's gallery" });
    await signOut(s);
  });
} catch (err) {
  await cleanup();
  await finish(s, err);
}
await cleanup();
await finish(s);
