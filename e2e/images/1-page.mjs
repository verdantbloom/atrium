// Images e2e (1/2): the /images page on Atrium API v1 (atrium-server spec/features/images.md) against a fake
// OpenAI-compatible image engine (e2e/images/lib/engine.mjs). Image creation off; create two images as a job followed
// over realtime (IMG-1, IMG-2, IMG-3); the engine's own revision; the viewer (arrows, Escape), download, copy; a queued
// job cancelled (IMG-13, IMG-14); edit an uploaded picture (IMG-9) and one of your images; an engine that fails
// (IMG-12) or sends nothing (IMG-11); delete (IMG-17); a user without the permission (IMG-4) and with it.
//
//   node e2e/images/1-page.mjs http://127.0.0.1:22446
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { axe, finish, launch, noSidewaysScroll, seeder, shots, signIn, signOut, sleep, waitFor } from '../lib.mjs';
import { enableImages, png, startEngine } from './lib/engine.mjs';

const SHOTS = process.env.ATRIUM_SHOTS || new URL('../../reports/ar-workspace', import.meta.url).pathname;
const FAILS = new URL('../../build/e2e-fail/images', import.meta.url).pathname;
const shot = (name, opts) => shots(s, SHOTS, `images-${name}`, opts);
const s = await launch(process.argv[2], { tag: 'images-page', out: FAILS });
const { page } = s;
const origin = new URL(s.BASE).origin;
const engine = await startEngine();
const tmp = fs.mkdtempSync(path.join(os.tmpdir(), 'atrium-images-'));
const downloads = path.join(tmp, 'downloads');
fs.mkdirSync(downloads);
const upload = path.join(tmp, 'harbour.png');
fs.writeFileSync(upload, png(48, 32));

const YOURS = '[data-testid="images-yours"] [data-testid="images-tile"]';
const LATEST = '[data-testid="images-latest"] [data-testid="images-tile"]';
const JOB = '[data-testid="images-latest"] [data-testid="images-job"]';
const count = (sel) => page.$$eval(sel, (els) => els.length);
const viewerTitle = () => page.$eval('[data-testid="images-viewer"] .ui-modal-title', (e) => e.textContent);
const loaded = (sel) => page.$$eval(sel, (els) => els.length > 0 && els.every((i) => i.complete && i.naturalWidth > 0));
const jobStatuses = () => page.$$eval(JOB, (els) => els.map((e) => e.dataset.status));

async function typeInto(sel, value) {
  await page.focus(sel);
  await page.keyboard.down('Control');
  await page.keyboard.press('KeyA');
  await page.keyboard.up('Control');
  await page.keyboard.press('Backspace');
  await page.type(sel, value);
}

async function toast(re) {
  await waitFor(async () => (await page.$$eval('[data-testid="toast"], .ui-toast', (els) => els.map((e) => e.textContent))).some((t) => re.test(t)), { what: `a toast ${re}` });
}

let err;
try {
  const seed = await seeder(s.BASE);

  await s.step('image creation off: the page says so and the composer has no switch', async () => {
    await signIn(s);
    await s.goto('/images', { waitFor: '[data-testid="images-off"]' });
    const body = await page.$eval('[data-testid="images-off"]', (e) => e.textContent);
    if (!/Image creation is off/.test(body)) throw new Error(`off state: ${body}`);
    if (await page.$('#images-prompt')) throw new Error('the form shows while image creation is off');
    await shot('off');
    await axe(s, 'images off');
    await s.goto('/', { waitFor: '#composer-input' });
    await sleep(300);
    if (await page.$('[data-testid="images-toggle"]')) throw new Error('the composer offers images while they are off');
  });

  await s.step('IMG-1 / IMG-2 / IMG-3 create two images: a job, followed over realtime, then the pictures', async () => {
    await enableImages(seed, engine);
    // the open page learns about the change from `instance.changed` / `/me`; a reload is what a person would do
    await s.goto('/images', { waitFor: '#images-prompt' });
    await waitFor(async () => /OpenAI/.test((await page.$eval('[data-testid="images-engine"]', (e) => e.textContent).catch(() => '')) || ''), { what: 'the engine line for admins' });
    await waitFor(async () => !(await page.$('[data-testid="images-yours"] .ui-skeleton')), { what: 'your images loaded' });
    await waitFor(async () => /Images you create here or in a chat show up here/.test(await page.$eval('[data-testid="images-yours"]', (e) => e.textContent)), { what: 'empty state' });
    // nothing typed: say what's missing, send nothing
    await page.click('[data-testid="images-submit"]');
    await waitFor(async () => /Describe the image first/.test(await page.$eval('[data-testid="images-form"]', (e) => e.textContent)), { what: 'the empty-prompt hint' });
    await page.type('#images-prompt', 'A lighthouse at dusk [revise]');
    await page.select('#images-count', '2');
    const since = Date.now();
    await page.click('[data-testid="images-submit"]');
    await waitFor(async () => (await count(LATEST)) === 2, { timeout: 30000, what: 'two new images' });
    await waitFor(() => loaded(`${LATEST} img`), { what: 'the new images to load' });
    await s.frame((f) => f.event === 'image_job.changed' && f.data?.status === 'succeeded' && f.data?.imageIds?.length === 2, { since, what: 'image_job.changed succeeded' });
    await waitFor(async () => (await count(YOURS)) === 2, { what: 'your images grow by two' });
    // the stored images (IMG-2) and the configured size (IMG-1)
    const job = (await seed.call('GET', '/api/v1/image-jobs?limit=5')).items[0];
    if (job.status !== 'succeeded' || job.request.size !== '512x512' || job.images.length !== 2) throw new Error(`job ${JSON.stringify(job).slice(0, 300)}`);
    const img = job.images[0];
    if (img.mode !== 'generate' || img.prompt !== 'A lighthouse at dusk [revise]' || !img.fileId || !(img.width > 0)) throw new Error(`image ${JSON.stringify(img)}`);
    // the engine's own revision is shown under the picture
    await page.waitForSelector(`${LATEST} [data-testid="images-revised"]`, { visible: true });
    // desktop only: the phone (touch) viewport reloads the page, and "Latest images" belong to this visit
    await shot('create', { sizes: [['1440', { width: 1440, height: 900 }]] });
    await axe(s, 'images page');
    await noSidewaysScroll(s, 'images page');
  });

  await s.step('viewer: open, arrows, Escape returns focus', async () => {
    await page.click(`${LATEST} [data-testid="images-open"]`);
    await page.waitForSelector('[data-testid="images-viewer"]', { visible: true });
    await waitFor(() => loaded('[data-testid="images-viewer-img"]'), { what: 'the big image' });
    if ((await viewerTitle()) !== 'Image 1 of 2') throw new Error(`title ${await viewerTitle()}`);
    await page.keyboard.press('ArrowRight');
    await waitFor(async () => (await viewerTitle()) === 'Image 2 of 2', { what: 'ArrowRight to the second image' });
    await page.click('[data-testid="images-viewer-next"]');
    await waitFor(async () => (await viewerTitle()) === 'Image 1 of 2', { what: 'next wraps around' });
    await page.keyboard.press('ArrowLeft');
    await waitFor(async () => (await viewerTitle()) === 'Image 2 of 2', { what: 'ArrowLeft wraps around' });
    await sleep(300);
    await axe(s, 'viewer');
    await page.screenshot({ path: path.join(SHOTS, 'images-viewer-1440.png') });
    await page.keyboard.press('Escape');
    await waitFor(async () => !(await page.$('[data-testid="images-viewer"]')), { what: 'the viewer to close' });
    const focus = await page.evaluate(() => document.activeElement?.dataset?.testid);
    if (focus !== 'images-open') throw new Error(`focus went to ${focus}`);
  });

  await s.step('download and copy a picture', async () => {
    const cdp = await page.createCDPSession();
    await cdp.send('Browser.setDownloadBehavior', { behavior: 'allow', downloadPath: downloads });
    await page.click(`${LATEST} [data-testid="images-download"]`);
    const file = await waitFor(() => fs.readdirSync(downloads).find((f) => /^atrium-a-lighthouse-at-dusk.*\.png$/.test(f)), { what: 'the downloaded file' });
    await sleep(200);
    if (!fs.readFileSync(path.join(downloads, file)).subarray(0, 8).equals(Buffer.from([137, 80, 78, 71, 13, 10, 26, 10]))) throw new Error('the download is not a PNG');
    await cdp.detach();
    await s.browser.defaultBrowserContext().overridePermissions(origin, ['clipboard-read', 'clipboard-write', 'clipboard-sanitized-write']);
    await page.bringToFront();
    await page.click(`${LATEST} [data-testid="images-copy"]`);
    await toast(/Image copied/);
    const types = await page.evaluate(async () => (await navigator.clipboard.read()).flatMap((i) => i.types));
    if (!types.includes('image/png')) throw new Error(`clipboard holds ${types}`);
  });

  await s.step('IMG-14 / IMG-13 one job at a time: the next waits, and a waiting job can be cancelled', async () => {
    await enableImages(seed, engine, { maxConcurrentJobsPerUser: 1 });
    await typeInto('#images-prompt', 'A slow sunrise [hold]');
    await page.select('#images-count', '1');
    await page.click('[data-testid="images-submit"]');
    await waitFor(() => engine.held === 1, { timeout: 20000, what: 'the engine holding the first job' });
    await typeInto('#images-prompt', 'A second picture that waits');
    await page.click('[data-testid="images-submit"]');
    await waitFor(async () => {
      const st = await jobStatuses();
      return st[0] === 'queued' && st[1] === 'running';
    }, { timeout: 20000, what: 'one running, one queued' }).catch(async (e) => {
      const api = (await seed.call('GET', '/api/v1/image-jobs?limit=2')).items.map((j) => j.status);
      const events = s.frames.filter((f) => f.event === 'image_job.changed').map((f) => f.data?.status);
      throw new Error(`${e.message}; page ${JSON.stringify(await jobStatuses())}, server ${JSON.stringify(api)}, events ${JSON.stringify(events)}`);
    });
    await page.screenshot({ path: path.join(SHOTS, 'images-queued-1440.png') });
    await page.click(`${JOB}[data-status="queued"] [data-testid="images-job-cancel"]`);
    await waitFor(async () => (await jobStatuses())[0] === 'cancelled', { what: 'cancelled' });
    await waitFor(async () => /Cancelled\. Nothing was kept\./.test(await page.$eval(JOB, (e) => e.innerText)), { what: 'the cancelled note' });
    engine.release();
    await waitFor(async () => (await jobStatuses())[1] === 'succeeded', { timeout: 30000, what: 'the first job done' });
    // the cancelled job made nothing, and it can't be cancelled again (IMG-13)
    const jobs = (await seed.call('GET', '/api/v1/image-jobs?limit=10')).items;
    const cancelled = jobs.find((j) => j.status === 'cancelled');
    if (!cancelled || cancelled.images.length) throw new Error('the cancelled job made images');
    const again = await seed.call('POST', `/api/v1/image-jobs/${jobs.find((j) => j.status === 'succeeded').id}/cancel`).then(() => null, (e) => e.code);
    if (again !== 'images.job_finished') throw new Error(`cancel a finished job: ${again}`);
    await enableImages(seed, engine, { maxConcurrentJobsPerUser: 2 });
  });

  await s.step('IMG-9 edit an uploaded picture', async () => {
    await page.click('#images-tab-edit');
    await page.waitForSelector('#images-edit-prompt', { visible: true });
    const before = await count(YOURS);
    await page.type('#images-edit-prompt', 'Make the sea stormy');
    await page.click('[data-testid="images-submit"]');
    await waitFor(async () => /Choose the image to change first/.test(await page.$eval('[data-testid="images-form"]', (e) => e.textContent)), { what: 'the missing-image hint' });
    await (await page.$('[data-testid="images-file-input"]')).uploadFile(upload);
    await waitFor(() => loaded('.images-source-img'), { what: 'the chosen picture' });
    // the picture is uploaded first (the preview shows at once): wait until it is stored
    await waitFor(async () => /Uploaded picture/.test(await page.$eval('[data-testid="images-source"]', (e) => e.innerText)), { what: 'the upload done' });
    await page.click('[data-testid="images-submit"]');
    await waitFor(async () => (await page.$$eval(JOB, (els) => els[0]?.dataset.status)) === 'succeeded' && /Make the sea stormy/.test(await page.$eval(JOB, (e) => e.innerText)), {
      timeout: 30000,
      what: 'the edited image',
    });
    await waitFor(async () => (await count(YOURS)) === before + 1, { what: 'your images grow by one' });
    const edit = engine.requests.filter((r) => r.path.endsWith('/images/edits')).at(-1);
    if (!edit || edit.imageParts.length !== 1 || !edit.imageParts[0].png) throw new Error('the engine got no image part');
    const job = (await seed.call('GET', '/api/v1/image-jobs?limit=1')).items[0];
    if (job.mode !== 'edit' || job.request.sourceFileIds?.length !== 1) throw new Error(`edit job ${JSON.stringify(job.request)}`);
    await shot('edit', { sizes: [['1440', { width: 1440, height: 900 }]] });
    await axe(s, 'edit');
  });

  await s.step('edit one of your images', async () => {
    await page.click('#images-tab-create');
    await page.waitForSelector('#images-prompt');
    await page.click(`${YOURS} [data-testid="images-edit"]`);
    await page.waitForSelector('#images-edit-prompt', { visible: true });
    await typeInto('#images-edit-prompt', 'Add a small boat');
    await page.click('[data-testid="images-submit"]');
    await waitFor(async () => /Add a small boat/.test(await page.$eval(JOB, (e) => e.innerText)) && (await jobStatuses())[0] === 'succeeded', { timeout: 30000, what: 'the edit of a stored image' });
    const job = (await seed.call('GET', '/api/v1/image-jobs?limit=1')).items[0];
    if (job.request.sourceImageIds?.length !== 1) throw new Error(`sources ${JSON.stringify(job.request)}`);
    await page.click('[data-testid="images-source-clear"]');
    await page.waitForSelector('[data-testid="images-source-pick"]');
    await page.click('#images-tab-create');
    await page.waitForSelector('#images-prompt');
  });

  await s.step('IMG-12 / IMG-11 an engine that fails, or sends nothing back, is explained', async () => {
    await typeInto('#images-prompt', 'Broken on purpose [fail]');
    await page.click('[data-testid="images-submit"]');
    await waitFor(async () => /The image service failed/.test((await page.$eval(`${JOB} [data-testid="images-job-error"]`, (e) => e.textContent).catch(() => '')) || ''), {
      timeout: 30000,
      what: 'the failure',
    });
    await typeInto('#images-prompt', 'Nothing comes back [empty]');
    await page.click('[data-testid="images-submit"]');
    await waitFor(async () => /The image service sent nothing back/.test((await page.$eval(`${JOB} [data-testid="images-job-error"]`, (e) => e.textContent).catch(() => '')) || ''), {
      timeout: 30000,
      what: 'the empty result',
    });
    await shot('error', { sizes: [['1440', { width: 1440, height: 900 }]] });
  });

  await s.step('the page at both sizes, with your images', async () => {
    await shot('page', { prepare: () => page.waitForSelector(YOURS, { visible: true }) });
    await noSidewaysScroll(s, 'images page with your images');
  });

  await s.step('IMG-17 delete an image', async () => {
    const before = await count(YOURS);
    const id = (await seed.call('GET', '/api/v1/images?limit=1')).items[0].id;
    const fileId = (await seed.call('GET', `/api/v1/images/${id}`)).fileId;
    await page.click(`${YOURS} [data-testid="images-delete"]`);
    await page.waitForSelector('[data-testid="confirm-dialog-confirm"]', { visible: true });
    await sleep(250);
    await axe(s, 'delete confirm');
    await page.click('[data-testid="confirm-dialog-confirm"]');
    await waitFor(async () => (await count(YOURS)) === before - 1, { what: 'one image fewer' });
    await toast(/Image deleted/);
    if ((await seed.call('GET', '/api/v1/images?limit=50')).items.some((i) => i.id === id)) throw new Error('still listed');
    const content = await fetch(`${s.BASE}/api/v1/files/${fileId}/content`, { headers: { Authorization: `Bearer ${seed.token}` } });
    if (content.status !== 404) throw new Error(`deleted image content: ${content.status}`);
  });

  await s.step('IMG-4 a user without the permission sees why; with it, only their own images', async () => {
    const robin = await seed.user({ name: 'Robin Painter' });
    const setDefaults = (on) => seed.call('PATCH', '/api/v1/permissions/defaults', { permissions: { 'features.image_generation': on, 'features.image_edit': on } });
    await setDefaults(false);
    await signOut(s);
    await signIn(s, robin);
    await s.goto('/images', { waitFor: '[data-testid="images-page"]' });
    await page.waitForSelector('[data-testid="images-not-allowed"]', { visible: true });
    if (await page.$('[data-testid="images-engine"]')) throw new Error('a user sees the admin engine line');
    await shot('no-permission');
    await axe(s, 'no permission');
    await s.goto('/', { waitFor: '#composer-input' });
    await sleep(300);
    if (await page.$('[data-testid="images-toggle"]')) throw new Error('the composer offers images without the permission');
    // the server says so too
    const refused = await seed.call('POST', '/api/v1/image-jobs', { mode: 'generate', prompt: 'x', n: 1 }, robin).then(() => null, (e) => e);
    if (refused?.status !== 403 || refused.code !== 'permission_denied') throw new Error(`without permission: ${refused?.status} ${refused?.code}`);
    await setDefaults(true);
    await s.goto('/images', { waitFor: '#images-prompt' });
    await waitFor(async () => !(await page.$('[data-testid="images-yours"] .ui-skeleton')), { what: 'your images loaded' });
    if ((await count(YOURS)) !== 0) throw new Error("Robin sees someone else's images");
    await page.type('#images-prompt', 'A red kite');
    await page.click('[data-testid="images-submit"]');
    await waitFor(async () => (await count(LATEST)) === 1, { timeout: 30000, what: "Robin's image" });
    await waitFor(async () => (await count(YOURS)) === 1, { what: "Robin's gallery" });
    await signOut(s);
  });
} catch (e) {
  err = e;
}
await engine.close().catch(() => {});
await finish(s, err);
