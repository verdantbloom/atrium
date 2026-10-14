// E2E: the public page /s/<token> on Atrium API v1, as readers see it: a public link read signed out with its image
// (SHARE-3, SHARE-9), a signed-in-only link (SHARE-4, sign in and come back), a people link for a granted user and
// for someone else (SHARE-5), unknown and expired links (SHARE-6), "Continue this chat" without `chat.import`, and
// with it (SHARE-14); then the owner loses the public permission and the link narrows (SHARE-8, SHARE-7).
import path from 'node:path';
import zlib from 'node:zlib';
import { fileURLToPath } from 'node:url';
import { launch, signIn, signOut, shots, axe, noSidewaysScroll, finish, seeder, waitFor, waitPath, sleep } from '../lib.mjs';

/** A solid-colour RGB PNG (a visible test image). */
function png(w, h, [r, g, b]) {
  const crcTable = Array.from({ length: 256 }, (_, n) => {
    let c = n;
    for (let k = 0; k < 8; k++) c = c & 1 ? 0xedb88320 ^ (c >>> 1) : c >>> 1;
    return c >>> 0;
  });
  const crc = (buf) => {
    let c = 0xffffffff;
    for (const x of buf) c = crcTable[(c ^ x) & 0xff] ^ (c >>> 8);
    return (c ^ 0xffffffff) >>> 0;
  };
  const chunk = (type, data) => {
    const len = Buffer.alloc(4);
    len.writeUInt32BE(data.length);
    const body = Buffer.concat([Buffer.from(type), data]);
    const sum = Buffer.alloc(4);
    sum.writeUInt32BE(crc(body));
    return Buffer.concat([len, body, sum]);
  };
  const ihdr = Buffer.alloc(13);
  ihdr.writeUInt32BE(w, 0);
  ihdr.writeUInt32BE(h, 4);
  ihdr.set([8, 2, 0, 0, 0], 8);
  const raw = Buffer.alloc((w * 3 + 1) * h);
  for (let y = 0; y < h; y++) for (let x = 0; x < w; x++) raw.set([r, g, b], y * (w * 3 + 1) + 1 + x * 3);
  return Buffer.concat([Buffer.from([137, 80, 78, 71, 13, 10, 26, 10]), chunk('IHDR', ihdr), chunk('IDAT', zlib.deflateSync(raw)), chunk('IEND', Buffer.alloc(0))]);
}

const HERE = path.dirname(fileURLToPath(import.meta.url));
const SHOTS = process.env.ATRIUM_SHOTS || path.resolve(HERE, '../../reports/ar-sidebar-share');
const s = await launch(process.argv[2], { tag: 'share-page', out: SHOTS });
const { page } = s;

const seed = await seeder(s.BASE);
await seed.shareModels();
const ann = await seed.user({ name: 'Ann Owner' });
const bob = await seed.user({ name: 'Bob Granted' });
const eve = await seed.user({ name: 'Eve Outside' });
const frank = await seed.user({ name: 'Frank Granted' });
// chat.import is off by default here (see 2-page.env); the Importers group gives it to Bob.
await seed.group({ name: 'Importers', memberIds: [bob.id], permissions: { 'chat.import': true } });
const asAnn = (method, p, body) => seed.call(method, p, body, ann);

// Ann's chat: a question with an image and a text file attached, and the reply.
const PNG = png(48, 48, [70, 199, 220]);
const img = await seed.file({ name: 'dot.png', content: PNG, type: 'image/png' }, ann);
const doc = await seed.file({ name: 'notes.txt', content: 'private notes', type: 'text/plain' }, ann);
const chat = await asAnn('POST', '/api/v1/chats', { models: ['mock'], title: 'Trip plan' });
const sent = await asAnn('POST', `/api/v1/chats/${chat.id}/messages`, {
  parentId: null,
  content: 'Plan a trip to Porto',
  models: ['mock'],
  attachments: [
    { type: 'file', fileId: img.id },
    { type: 'file', fileId: doc.id },
  ],
});
await seed.waitRun(sent.run.id, ann);
const share = async (chatId, body) => {
  const l = await asAnn('POST', `/api/v1/chats/${chatId}/share`, body);
  return l;
};
const publicLink = await share(chat.id, { audience: 'public' });
const other = async (title) => {
  const c = await asAnn('POST', '/api/v1/chats', { models: ['mock'], title });
  await seed.send(c.id, `About ${title}`, {}, ann);
  return c;
};
const signedLink = await share((await other('For members')).id, { audience: 'signed_in' });
const peopleLink = await share((await other('For Bob and Frank')).id, {
  audience: 'people',
  grants: [
    { principalType: 'user', principalId: bob.id },
    { principalType: 'user', principalId: frank.id },
  ],
});
const expiringLink = await share((await other('Soon gone')).id, { audience: 'public', expiresAt: new Date(Date.now() + 4000).toISOString() });

const problem = () => page.$eval('[data-testid="share-problem"]', (e) => e.dataset.problem).catch(() => null);
async function openShared(token, ready = '[data-testid="share-title"], [data-testid="share-problem"]') {
  await s.goto(`/s/${token}`, { waitFor: ready });
}

try {
  await s.step('SHARE-3/9: a public link, signed out: the transcript, its image, no owner', async () => {
    await openShared(publicLink.token);
    await page.waitForSelector('[data-testid="share-message-assistant"]', { visible: true });
    const user = await page.$eval('[data-testid="share-message-user"]', (e) => e.innerText);
    if (!/Plan a trip to Porto/.test(user)) throw new Error(`user turn: ${user}`);
    const meta = await page.$eval('[data-testid="share-page-meta"]', (e) => e.innerText);
    if (/Shared by/.test(meta)) throw new Error(`anonymous readers see the owner: ${meta}`);
    // The image comes through the link's file endpoint; the text file is shown by name only.
    const src = await page.$eval('[data-testid="share-image"]', (e) => e.getAttribute('src'));
    if (!src.startsWith(`/api/v1/shared/${publicLink.token}/files/`)) throw new Error(`image src: ${src}`);
    await waitFor(() => page.$eval('[data-testid="share-image"]', (e) => e.complete && e.naturalWidth === 48), { what: 'image loaded' });
    const names = await page.$$eval('[data-testid="share-attachment"]', (els) => els.map((e) => e.innerText.trim()));
    if (names.join() !== 'notes.txt') throw new Error(`attachments by name: ${names}`);
    await page.waitForSelector('[data-testid="share-sign-in-continue"]', { visible: true });
    await shots(s, SHOTS, 'shared-page', { prepare: () => page.waitForSelector('[data-testid="share-message-assistant"]', { visible: true }) });
    await sleep(400);
    await axe(s, 'shared page');
    await noSidewaysScroll(s, 'shared page');
  });

  await s.step('SHARE-16: the page and its JSON are served with no-store, no-referrer, noindex', async () => {
    for (const url of [`${s.BASE}/s/${publicLink.token}`, `${s.BASE}/api/v1/shared/${publicLink.token}`]) {
      const r = await fetch(url);
      const want = { 'cache-control': /no-store/, 'referrer-policy': /no-referrer/, 'x-robots-tag': /noindex, nofollow/ };
      for (const [k, re] of Object.entries(want)) if (!re.test(r.headers.get(k) || '')) throw new Error(`${url}: ${k}: ${r.headers.get(k)}`);
    }
    if (!/<script[^>]+atrium\.js/.test(await (await fetch(`${s.BASE}/s/${publicLink.token}`)).text())) throw new Error('/s/<token> is not Atrium');
  });

  await s.step('SHARE-6: an unknown link and an expired one', async () => {
    s.expectHttp(404, /^\/api\/v1\/shared\/[^/]+$/, 'GET');
    s.expectHttp(410, /^\/api\/v1\/shared\/[^/]+$/, 'GET');
    await openShared('AAAAAAAAAAAAAAAAAAAAAA');
    if ((await problem()) !== 'NotFound') throw new Error(`unknown: ${await problem()}`);
    await shots(s, SHOTS, 'shared-not-found');
    await waitFor(() => Date.now() > Date.parse(expiringLink.expiresAt) + 500, { what: 'the link to expire', timeout: 10000 });
    await openShared(expiringLink.token);
    if ((await problem()) !== 'Expired') throw new Error(`expired: ${await problem()}`);
    // The owner opens it again (no expiry): readable.
    await asAnn('PATCH', `/api/v1/share-links/${expiringLink.id}`, { expiresAt: null });
    await openShared(expiringLink.token);
    await page.waitForSelector('[data-testid="share-title"]', { visible: true });
  });

  await s.step('SHARE-4: a signed-in link asks to sign in, and comes back after sign-in', async () => {
    s.expectHttp(401, /^\/api\/v1\/shared\/[^/]+$/, 'GET');
    await openShared(signedLink.token);
    if ((await problem()) !== 'SignInNeeded') throw new Error(`signed out: ${await problem()}`);
    await shots(s, SHOTS, 'shared-sign-in');
    await s.navigating(() => page.click('[data-testid="share-problem-sign-in"]'));
    await page.waitForSelector('#email', { visible: true });
    await page.type('#email', eve.email);
    await page.type('#password', eve.password);
    await s.navigating(() => page.click('[data-testid="auth-submit"]'));
    await waitPath(s, new RegExp(`^/s/${signedLink.token}$`));
    await page.waitForSelector('[data-testid="share-message-assistant"]', { visible: true });
    const meta = await page.$eval('[data-testid="share-page-meta"]', (e) => e.innerText);
    if (!/Shared by Ann Owner/.test(meta)) throw new Error(`signed-in readers see the owner: ${meta}`);
  });

  await s.step('SHARE-5: a people link refuses someone not on it', async () => {
    s.expectHttp(403, /^\/api\/v1\/shared\/[^/]+$/, 'GET');
    await openShared(peopleLink.token);
    if ((await problem()) !== 'NoAccess') throw new Error(`Eve: ${await problem()}`);
    await shots(s, SHOTS, 'shared-no-access');
    await sleep(400);
    await axe(s, 'shared no access');
    await s.goto('/', { waitFor: '[data-testid="user-menu"]' });
    await signOut(s);
  });

  await s.step('SHARE-5: a granted reader without chat.import reads it but cannot continue', async () => {
    await signIn(s, frank);
    await openShared(peopleLink.token);
    await page.waitForSelector('[data-testid="share-message-assistant"]', { visible: true });
    const end = await page.$eval('.share-page-end', (e) => e.innerText);
    if (!/turned off for you/.test(end)) throw new Error(`end: ${end}`);
    if (!(await page.$eval('[data-testid="share-continue"]', (e) => e.disabled))) throw new Error('continue enabled');
    if (await page.$('[data-testid="share-continue-head"]')) throw new Error('continue offered in the header');
    await s.goto('/', { waitFor: '[data-testid="user-menu"]' });
    await signOut(s);
  });

  // BACKEND-GAP ar-sidebar-share-2: atrium-server answers `POST /shared/{token}/continue` with 501 not_implemented
  // ("Copying a shared chat needs the chats module."). Re-enable when fixed.
  const BACKEND_GAP_AR_SIDEBAR_SHARE_2 = true;
  if (!BACKEND_GAP_AR_SIDEBAR_SHARE_2) {
    await s.step('SHARE-14: continue this chat: a copy in the reader’s chats opens', async () => {
      await signIn(s, bob);
      await openShared(peopleLink.token);
      await page.waitForSelector('[data-testid="share-continue"]:not([disabled])', { visible: true });
      await s.navigating(() => page.click('[data-testid="share-continue"]'));
      await waitFor(() => /^\/c\//.test(new URL(page.url()).pathname), { what: 'the copy opened' });
      const id = new URL(page.url()).pathname.slice(3);
      const copy = await seed.call('GET', `/api/v1/chats/${id}`, undefined, bob);
      if (copy.title !== 'Copy of For Bob and Frank') throw new Error(`copy title: ${copy.title}`);
      await page.waitForSelector(`[data-testid="sidebar-panel"] a[data-chat-id="${id}"]`, { visible: true });
      await s.goto('/', { waitFor: '[data-testid="user-menu"]' });
      await signOut(s);
    });
  } else {
    console.error(`[${s.tag}] skipped: "SHARE-14: continue this chat" (BACKEND-GAP ar-sidebar-share-2)`);
  }

  await s.step('SHARE-8/7: the owner loses the public permission: the link narrows, Public is not offered', async () => {
    await seed.call('PUT', '/api/v1/permissions/defaults', { permissions: { 'sharing.chats_public': false } });
    // Anonymous readers are now asked to sign in (effective audience signed_in), though the stored one is public.
    s.expectHttp(401, /^\/api\/v1\/shared\/[^/]+$/, 'GET');
    await openShared(publicLink.token);
    if ((await problem()) !== 'SignInNeeded') throw new Error(`anonymous after narrowing: ${await problem()}`);
    if ((await asAnn('GET', `/api/v1/share-links/${publicLink.id}`)).effectiveAudience !== 'signed_in') throw new Error('effectiveAudience');
    await signIn(s, ann);
    await s.goto(`/c/${chat.id}`, { waitFor: '[data-testid="share-open"]' });
    await page.click('[data-testid="share-open"]');
    await page.waitForSelector('[data-testid="share-narrowed"]', { visible: true });
    // The stored audience stays chosen; Public can't be picked again once left.
    if (!(await page.$eval('[data-testid="share-audience-public"]', (e) => e.checked))) throw new Error('stored audience not shown');
    await page.click('[data-testid="share-audience-signed_in"]');
    await waitFor(async () => (await asAnn('GET', `/api/v1/share-links/${publicLink.id}`)).audience === 'signed_in', { what: 'signed_in' });
    await waitFor(() => page.$eval('[data-testid="share-audience-public"]', (e) => e.disabled), { what: 'Public disabled' });
    await shots(s, SHOTS, 'share-dialog-narrowed', {
      sizes: [['1440', { width: 1440, height: 900 }]],
    });
    await page.keyboard.press('Escape');
    await page.waitForSelector('[data-testid="share-dialog"]', { hidden: true });
  });
} catch (err) {
  await finish(s, err);
}
await finish(s);
