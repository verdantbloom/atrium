// Knowledge e2e (admin, external sources): connect a Qdrant collection (the harness's fake Qdrant) as a read-only
// knowledge base, a refused connection (the test search finds nothing), a second base on the stored connection,
// the external base's page with a test search, and the read-only guards.
//
//   node e2e/knowledge/3-external.mjs http://127.0.0.1:21300
// Starts the fake Qdrant on <port>+2 and stops it at the end. Embeddings point at the mock LLM during the test and
// are restored afterwards.
import { spawn } from 'node:child_process';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { api, apiToken, axe, finish, launch, noSidewaysScroll, pathOf, shots, signIn, sleep, waitFor, waitPath } from '../lib.mjs';
import { SHOTS, dialogClosed, dialogOpen, dialogText, expectText, expectToast } from './helpers.js';

const HERE = path.dirname(fileURLToPath(import.meta.url));
const REPO = path.resolve(HERE, '../../..');
const s = await launch(process.argv[2], { tag: 'knowledge-external', out: SHOTS });
const { page } = s;
const BASE = s.BASE;
const port = Number(new URL(BASE).port);
const QDRANT = `http://127.0.0.1:${port + 2}`;
const MOCK = `http://127.0.0.1:${port + 1}/v1`;

let qdrant;
let admin;
let embedding;

async function fill(id, value) {
  await page.$eval(`#${id}`, (e) => e.select?.());
  await page.type(`#${id}`, value);
}

async function openDialog() {
  await page.waitForSelector('[data-testid="knowledge-external-new"]', { visible: true });
  await page.click('[data-testid="knowledge-external-new"]');
  await dialogOpen(s, 'knowledge-external-dialog');
  await waitFor(async () => (await page.$$eval('[data-testid="knowledge-external-dialog"] select option', (els) => els.length)) > 0, { what: 'connections loaded' });
}

/** Put the embedding settings back and stop the fake Qdrant (before `finish`, which exits). */
async function cleanup() {
  if (admin && embedding) {
    await api(BASE, admin, 'POST', '/api/v1/retrieval/embedding/update', {
      RAG_EMBEDDING_ENGINE: embedding.RAG_EMBEDDING_ENGINE,
      RAG_EMBEDDING_MODEL: embedding.RAG_EMBEDDING_MODEL,
      RAG_EMBEDDING_BATCH_SIZE: embedding.RAG_EMBEDDING_BATCH_SIZE,
      openai_config: embedding.openai_config,
      ollama_config: embedding.ollama_config,
    }).catch((e) => console.error(`[knowledge-external] restoring embeddings: ${e.message}`));
  }
  qdrant?.kill();
  await sleep(50);
}

try {
  await s.step('setup: fake Qdrant, embeddings on the mock LLM', async () => {
    qdrant = spawn(process.execPath, [path.join(REPO, 'harness/fakes/qdrant/server.mjs'), String(port + 2)], { stdio: 'ignore' });
    await waitFor(async () => (await fetch(`${QDRANT}/health`).catch(() => null))?.ok === true, { what: 'fake qdrant up' });
    admin = await apiToken(BASE);
    embedding = await api(BASE, admin, 'GET', '/api/v1/retrieval/embedding');
    await api(BASE, admin, 'POST', '/api/v1/retrieval/embedding/update', {
      RAG_EMBEDDING_ENGINE: 'openai',
      RAG_EMBEDDING_MODEL: 'text-embedding-3-small',
      RAG_EMBEDDING_BATCH_SIZE: 1,
      openai_config: { url: MOCK, key: 'mock' },
    });
    await signIn(s);
  });

  await s.step('connect: required fields, then a refused test search', async () => {
    await s.goto('/workspace/knowledge', { waitFor: '[data-testid="knowledge-list-page"]' });
    await s.idle();
    await openDialog();
    await page.click('[data-testid="knowledge-external-save"]');
    await waitFor(async () => /Give it a name/.test(await dialogText(s, 'knowledge-external-dialog')), { what: 'name required' });
    await fill('knowledge-external-name', 'Geo facts');
    await fill('knowledge-external-description', 'Capitals and countries, from the vector store.');
    await page.click('[data-testid="knowledge-external-save"]');
    await waitFor(async () => /Enter the address/.test(await dialogText(s, 'knowledge-external-dialog')), { what: 'address required' });
    await fill('knowledge-external-endpoint', QDRANT);
    await fill('knowledge-external-collection', 'empty');
    await fill('knowledge-external-content', 'payload.text');
    await fill('knowledge-external-test', 'capital');
    s.expectHttp(400, /\/api\/v1\/knowledge\/external\/source\/create$/, 'POST');
    await page.click('[data-testid="knowledge-external-save"]');
    await waitFor(async () => /returned no results/.test(await dialogText(s, 'knowledge-external-dialog')), { what: 'refused: no results' });
    await axe(s, 'external dialog');
    await page.screenshot({ path: path.join(SHOTS, 'external-dialog-1440.png') });
  });

  let kbId;
  await s.step('connect: a collection with documents', async () => {
    await fill('knowledge-external-collection', 'docs');
    await s.navigating(async () => {
      await page.click('[data-testid="knowledge-external-save"]');
      await waitPath(s, /^\/workspace\/knowledge\/[0-9a-f-]{36}$/);
    });
    kbId = pathOf(s).split('/').pop();
    await expectToast(s, /Connected “Geo facts”/);
    await page.waitForSelector('[data-testid="knowledge-external"]', { visible: true });
    await expectText(s, /External/);
    const facts = await page.$eval('.knowledge-facts', (e) => e.innerText);
    if (!/qdrant/.test(facts) || !/docs/.test(facts) || !/payload\.text/.test(facts)) throw new Error(`facts: ${facts}`);
    // Read-only here: no file list, no sync.
    if (await page.$('[data-testid="knowledge-files"]')) throw new Error('files panel on an external base');
    await page.click('[data-testid="knowledge-menu"]');
    await page.waitForSelector('[data-testid="knowledge-edit"]', { visible: true });
    if (await page.$('[data-testid="knowledge-sync"]')) throw new Error('sync offered on an external base');
    await page.keyboard.press('Escape');
    const kb = await api(BASE, admin, 'GET', `/api/v1/knowledge/${kbId}`);
    if (kb.meta?.source !== 'external' || kb.meta.external.source.name !== 'docs') throw new Error(`stored: ${JSON.stringify(kb.meta)}`);
  });

  await s.step('try a search against the source', async () => {
    await page.type('#knowledge-try-query', 'capital');
    await page.click('[data-testid="knowledge-try"]');
    await page.waitForSelector('[data-testid="knowledge-hits"]', { visible: true });
    const hits = await page.$eval('[data-testid="knowledge-hits"]', (e) => e.innerText);
    if (!/Paris is the capital of France\./.test(hits) || !/geo\.md/.test(hits)) throw new Error(`hits: ${hits}`);
    await s.idle();
    await axe(s, 'external page');
    await shots(s, SHOTS, 'external', {
      prepare: async () => {
        await page.waitForSelector('[data-testid="knowledge-external"]', { visible: true });
        if (!(await page.$('[data-testid="knowledge-hits"]'))) {
          await page.type('#knowledge-try-query', 'capital');
          await page.click('[data-testid="knowledge-try"]');
          await page.waitForSelector('[data-testid="knowledge-hits"]', { visible: true });
        }
      },
    });
    await noSidewaysScroll(s, 'external page');
  });

  await s.step('a second base on the stored connection', async () => {
    await s.goto('/workspace/knowledge', { waitFor: '[data-testid="knowledge-list-page"]' });
    await s.idle();
    await openDialog();
    // The stored connection is preselected, so no address or test search is asked for.
    if (await page.$('#knowledge-external-endpoint')) throw new Error('address asked with a stored connection');
    await fill('knowledge-external-name', 'Geo scalar');
    await fill('knowledge-external-collection', 'scalar');
    await fill('knowledge-external-content', 'payload.text');
    await s.navigating(async () => {
      await page.click('[data-testid="knowledge-external-save"]');
      await waitPath(s, /^\/workspace\/knowledge\/[0-9a-f-]{36}$/);
    });
    await page.waitForSelector('[data-testid="knowledge-external"]', { visible: true });
    const connections = await api(BASE, admin, 'GET', '/api/v1/knowledge/external/connections');
    if (connections.items.length !== 1) throw new Error(`${connections.items.length} connections`);
    await page.type('#knowledge-try-query', 'anything');
    await page.click('[data-testid="knowledge-try"]');
    await waitFor(async () => /Scalar metadata\./.test(await page.$eval('[data-testid="knowledge-hits"]', (e) => e.innerText).catch(() => '')), { what: 'scalar hit' });
  });

  await s.step('the list marks external bases', async () => {
    await s.goto('/workspace/knowledge', { waitFor: '[data-testid="knowledge-card"]' });
    await s.idle();
    const card = await page.$$eval('[data-testid="knowledge-card"]', (els) => els.find((e) => e.innerText.includes('Geo facts'))?.innerText || '');
    if (!/External/.test(card)) throw new Error(`card: ${card}`);
    if (/\d+ files?/.test(card)) throw new Error('external card shows a file count');
  });

  await cleanup();
  await finish(s);
} catch (err) {
  await cleanup();
  await finish(s, err);
}
