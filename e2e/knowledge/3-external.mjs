// Knowledge e2e, external bases (admins), on Atrium API v1 (atrium-server spec/features/knowledge.md rules 22–24):
// without a vector connection the dialog says where to add one; a collection whose vector size differs from the
// embedding model is refused (KB-24, embedding_mismatch); "Try a search" before creating; the created base shows its
// source and no files (KB-23, KB-24); its search returns passages with the file name from the metadata (KB-25); the
// list marks it; a non-admin can't create one (KB-24).
//
//   node e2e/knowledge/3-external.mjs http://127.0.0.1:22444
import { axe, finish, launch, noSidewaysScroll, pathOf, seeder, shots, signIn, waitFor, waitPath } from '../lib.mjs';
import { embed, fakeQdrant } from './fakes.js';
import { FAILS, SHOTS, dialogClosed, dialogOpen, dialogText, expectText, expectToast, shotName, useMockEmbeddings } from './helpers.js';

const s = await launch(process.argv[2], { tag: 'knowledge-external', out: FAILS });
const { page } = s;
const MOCK = `http://127.0.0.1:${Number(new URL(s.BASE).port) + 1}/v1`;
const DESKTOP = { width: 1440, height: 900 };
let qdrant;
let err;

async function fill(id, value) {
  await page.$eval(`#${id}`, (e) => e.select?.());
  await page.type(`#${id}`, value);
}

async function openDialog() {
  await page.waitForSelector('[data-testid="knowledge-external-new"]', { visible: true });
  await page.click('[data-testid="knowledge-external-new"]');
  await dialogOpen(s, 'knowledge-external-dialog');
}

try {
  const seed = await seeder(s.BASE);
  await useMockEmbeddings(seed);
  const facts = [
    { text: 'Paris is the capital of France.', source: 'geo.md' },
    { text: 'Berlin is the capital of Germany.', source: 'geo.md' },
    { text: 'The Danube flows into the Black Sea.', source: 'rivers.md' },
  ];
  const vectors = await embed(MOCK, facts.map((f) => f.text));
  const size = vectors[0].length;
  qdrant = await fakeQdrant({
    docs: { size, points: facts.map((f, i) => ({ vector: vectors[i], payload: { text: f.text, source: f.source, region: 'europe' } })) },
    wide: { size: size * 2, points: [] },
  });

  await s.step('without a vector connection the dialog says where to add one', async () => {
    await signIn(s);
    await s.goto('/workspace/knowledge', { waitFor: '[data-testid="knowledge-list-page"]' });
    await s.idle();
    await openDialog();
    await page.waitForSelector('[data-testid="knowledge-external-no-connections"]', { visible: true });
    await page.keyboard.press('Escape');
    await dialogClosed(s, 'knowledge-external-dialog');
  });

  let kbId;
  await s.step('KB-24 a collection of another vector size is refused; a test search; then the base is created', async () => {
    // vector connections are added by admins in the admin settings (another screen): here through the API
    await seed.call('POST', '/api/v1/admin/vector-connections', { name: 'Fake store', provider: 'qdrant', endpoint: qdrant.url });
    await s.goto('/workspace/knowledge', { waitFor: '[data-testid="knowledge-list-page"]' });
    await s.idle();
    await openDialog();
    await waitFor(async () => (await page.$$eval('#knowledge-external-connection option', (els) => els.length)) > 0, { what: 'connections loaded' });
    await page.click('[data-testid="knowledge-external-save"]');
    await waitFor(async () => /Give it a name/.test(await dialogText(s, 'knowledge-external-dialog')), { what: 'name required' });
    await fill('knowledge-external-name', 'Geo facts');
    await fill('knowledge-external-description', 'Capitals and countries, from the vector store.');
    await fill('knowledge-external-collection', 'wide');
    await fill('knowledge-external-text-field', 'payload.text');
    s.expectHttp(422, /^\/api\/v1\/knowledge-bases$/, 'POST');
    await page.click('[data-testid="knowledge-external-save"]');
    await page.waitForSelector('[data-testid="knowledge-external-error"]', { visible: true, timeout: 20000 });
    const error = await page.$eval('[data-testid="knowledge-external-error"]', (e) => e.innerText);
    if (!/vector|size|embedding/i.test(error)) throw new Error(`error: ${error}`);
    await fill('knowledge-external-collection', 'docs');
    await fill('knowledge-external-test', 'capital of France');
    await page.click('[data-testid="knowledge-external-try"]');
    await page.waitForSelector('[data-testid="knowledge-external-trial"]', { visible: true, timeout: 20000 });
    if (!/found 3 passages/.test(await page.$eval('[data-testid="knowledge-external-trial"]', (e) => e.innerText))) throw new Error('trial');
    await axe(s, 'external dialog');
    await shots(s, SHOTS, shotName('external-dialog'), { sizes: [['1440', DESKTOP]] });
    await s.navigating(async () => {
      await page.click('[data-testid="knowledge-external-save"]');
      await waitPath(s, /^\/workspace\/knowledge\/[0-9a-f-]{36}$/);
    });
    kbId = pathOf(s).split('/').pop();
    await expectToast(s, /Connected “Geo facts”/);
    const kb = await seed.call('GET', `/api/v1/knowledge-bases/${kbId}`);
    if (kb.kind !== 'external' || kb.fileCount !== null || kb.external?.collection !== 'docs') throw new Error(`stored ${JSON.stringify(kb).slice(0, 400)}`);
  });

  await s.step('KB-23 the external base shows its source and no files or sync', async () => {
    await page.waitForSelector('[data-testid="knowledge-external"]', { visible: true });
    const source = await page.$eval('[data-testid="knowledge-external"]', (e) => e.innerText);
    if (!/qdrant/i.test(source) || !/docs/.test(source) || !/payload\.text/.test(source)) throw new Error(`source: ${source}`);
    if (await page.$('[data-testid="knowledge-files"]')) throw new Error('files panel on an external base');
    await page.click('[data-testid="knowledge-menu"]');
    await page.waitForSelector('[data-testid="knowledge-edit"]', { visible: true });
    if (await page.$('[data-testid="knowledge-sync"]')) throw new Error('sync offered on an external base');
    await page.keyboard.press('Escape');
    // the server refuses files on it (KB-23)
    const refused = await seed.call('POST', `/api/v1/knowledge-bases/${kbId}/folders`, { name: 'x' }).then(() => null, (e) => e);
    if (refused?.status !== 409 || refused.code !== 'knowledge.external') throw new Error(`folder on external: ${refused?.status}`);
  });

  await s.step('KB-25 try a search: passages with their score and the file name from the metadata', async () => {
    await page.click('#knowledge-tab-search');
    await page.waitForSelector('#knowledge-query-input', { visible: true });
    await page.type('#knowledge-query-input', 'Paris is the capital of France.');
    await page.click('[data-testid="knowledge-query-run"]');
    await page.waitForSelector('[data-testid="knowledge-hit"]', { visible: true, timeout: 20000 });
    const first = await page.$eval('[data-testid="knowledge-hit"]', (e) => e.innerText);
    if (!/Paris is the capital of France\./.test(first) || !/geo\.md/.test(first)) throw new Error(`first hit: ${first}`);
    if (!qdrant.searches.some((q) => q.collection === 'docs' && q.with_payload)) throw new Error('the store was not searched');
    await s.idle();
    await axe(s, 'external page');
    await shots(s, SHOTS, shotName('external'), { prepare: () => page.waitForSelector('#knowledge-query-input', { visible: true }) });
    await noSidewaysScroll(s, 'external page');
  });

  await s.step('the list marks external bases (no file count); a non-admin cannot create one', async () => {
    await s.goto('/workspace/knowledge', { waitFor: '[data-testid="knowledge-card"]' });
    await s.idle();
    const card = await page.$$eval('[data-testid="knowledge-card"]', (els) => els.find((e) => e.innerText.includes('Geo facts'))?.innerText || '');
    if (!/External/.test(card)) throw new Error(`card: ${card}`);
    if (/\d+ files?/.test(card)) throw new Error('external card shows a file count');
    const builder = await seed.user({ name: 'Kn External Builder' });
    await seed.group({ name: 'Kn Ext Builders', memberIds: [builder.id], permissions: { 'workspace.knowledge': true } });
    const conn = (await seed.call('GET', '/api/v1/admin/vector-connections')).items[0];
    const refused = await seed
      .call('POST', '/api/v1/knowledge-bases', { name: 'x', external: { vectorConnectionId: conn.id, collection: 'docs', textField: 'payload.text' } }, builder)
      .then(() => null, (e) => e.status);
    if (refused !== 403) throw new Error(`a non-admin external base: ${refused ?? 'created'}`);
    await expectText(s, /Geo facts/);
  });
} catch (e) {
  err = e;
}
await qdrant?.close().catch(() => {});
await finish(s, err);
