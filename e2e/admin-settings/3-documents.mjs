// Admin › Settings › Documents and Files on Atrium API v1: the embedding service (a stored key never follows a new
// address), the check, chunking rules, reindexing, vector stores, uploads and text extraction.
//
//   node e2e/admin-settings/3-documents.mjs http://127.0.0.1:22460
import http from 'node:http';
import { axe, finish, launch, noSidewaysScroll, seeder, shots, signIn, waitFor } from '../lib.mjs';
import { SHOTS, choose, click, confirm, fieldError, fill, gone, openSection, save, valueOf } from './helpers.js';

const s = await launch(process.argv[2], { tag: 'admin-documents', out: SHOTS });
const { page } = s;
const mockPort = Number(new URL(s.BASE).port) + 1;
const mock = `http://127.0.0.1:${mockPort}/v1`;

// A local stand-in that answers like Qdrant (collections list, health), bound to an ephemeral port.
const qdrant = await (async () => {
  const requests = [];
  const server = http.createServer((req, res) => {
    requests.push(`${req.method} ${req.url}`);
    res.writeHead(200, { 'Content-Type': 'application/json' });
    res.end(JSON.stringify({ result: { collections: [] }, status: 'ok', time: 0, title: 'qdrant - vector search engine', version: '1.12.0' }));
  });
  await new Promise((r) => server.listen(0, '127.0.0.1', r));
  return { base: `http://127.0.0.1:${server.address().port}`, requests, close: () => new Promise((r) => server.close(r)) };
})();

try {
  const seed = await seeder(s.BASE);
  await signIn(s);

  await s.step('the documents section: the built-in embedding model, the status, the vector store', async () => {
    await openSection(s, 'documents');
    if ((await valueOf(s, 'as-retrieval-embedding-engine')) !== 'local_onnx') throw new Error('engine');
    await page.waitForSelector('[data-testid="as-vector-connections"]');
    await shots(s, SHOTS, 'admin-settings-documents');
    await axe(s, 'documents');
    await noSidewaysScroll(s, 'documents');
  });

  await s.step('an OpenAI-compatible embedding service: saved, the key masked, the check works', async () => {
    await choose(s, 'as-retrieval-embedding-engine', 'openai');
    await fill(s, 'as-retrieval-embedding-model', 'mock');
    await fill(s, 'as-retrieval-embedding-baseurl', mock);
    await fill(s, 'as-retrieval-embedding-apikey', 'sk-embed-1');
    await save(s, 'retrieval');
    const st = await seed.call('GET', '/api/v1/admin/settings/retrieval');
    if (st.embedding.engine !== 'openai' || st.embedding.apiKey !== '********' || st.embedding.baseUrl !== mock) throw new Error(JSON.stringify(st.embedding));
    await waitFor(async () => (await valueOf(s, 'as-retrieval-embedding-apikey')) === '********', { what: 'masked' });
    await click(s, '[data-testid="as-retrieval-check"]');
    await waitFor(() => page.$eval('[data-testid="as-retrieval-check-result"]', (r) => /OK/.test(r.innerText)).catch(() => false), { what: 'check ok' });
  });

  await s.step('ADMIN-41 a new address with the masked key is refused; typing the key again saves it', async () => {
    s.expectHttp(422, /^\/api\/v1\/admin\/settings\/retrieval$/, 'PATCH');
    await fill(s, 'as-retrieval-embedding-baseurl', `http://localhost:${mockPort}/v1`);
    await click(s, '[data-testid="as-retrieval-save"]');
    await waitFor(async () => !!(await fieldError(s, 'as-retrieval-embedding-apikey')), { what: 'secret_required on the key' });
    if ((await seed.call('GET', '/api/v1/admin/settings/retrieval')).embedding.baseUrl !== mock) throw new Error('the address changed');
    await fill(s, 'as-retrieval-embedding-apikey', 'sk-embed-2');
    await save(s, 'retrieval');
    const saved = (await seed.call('GET', '/api/v1/admin/settings/retrieval')).embedding.baseUrl;
    if (saved !== `http://localhost:${mockPort}/v1`) throw new Error(`not saved: ${saved}`);
  });

  await s.step('chunking: the overlap must be smaller than the chunk size', async () => {
    await fill(s, 'as-retrieval-chunking-chunksize', '500');
    await fill(s, 'as-retrieval-chunking-chunkoverlap', '600');
    await click(s, '[data-testid="as-retrieval-save"]');
    await waitFor(async () => /smaller than the chunk size/.test((await fieldError(s, 'as-retrieval-chunking-chunkoverlap')) || ''), { what: 'overlap check' });
    await fill(s, 'as-retrieval-chunking-chunkoverlap', '50');
    await save(s, 'retrieval');
    const st = await seed.call('GET', '/api/v1/admin/settings/retrieval');
    if (st.chunking.chunkSize !== 500 || st.chunking.chunkOverlap !== 50) throw new Error(JSON.stringify(st.chunking));
  });

  await s.step('reindex the knowledge bases: the job runs to the end', async () => {
    await seed.knowledgeBase({ name: 'Handbook' });
    await click(s, '[data-testid="as-reindex-start"]');
    await confirm(s);
    await waitFor(() => page.$eval('[data-testid="as-reindex-result"]', (r) => /Reindexed/.test(r.innerText)).catch(() => false), { timeout: 30000, what: 'reindexed' });
  });

  await s.step('a vector store that does not answer is refused; one that answers is added, then removed', async () => {
    s.expectHttp(422, /^\/api\/v1\/admin\/vector-connections$/, 'POST');
    await click(s, '[data-testid="as-vector-add"]');
    await page.waitForSelector('[data-testid="as-vector-editor"]', { visible: true });
    await fill(s, 'as-vector-name', 'Team Qdrant');
    await choose(s, 'as-vector-provider', 'qdrant');
    await fill(s, 'as-vector-endpoint', `http://127.0.0.1:${mockPort + 8}`);
    await click(s, '[data-testid="as-vector-save"]');
    await waitFor(() => page.$eval('[data-testid="as-vector-editor"]', (d) => /could not be reached/.test(d.innerText)), { what: 'unreachable' });
    await fill(s, 'as-vector-endpoint', qdrant.base);
    await click(s, '[data-testid="as-vector-save"]');
    await gone(s, '[data-testid="as-vector-editor"]');
    await page.waitForSelector('[data-testid="as-vector-row"]');
    const list = await seed.call('GET', '/api/v1/admin/vector-connections');
    if (list.items.length !== 1 || list.items[0].provider !== 'qdrant') throw new Error(JSON.stringify(list));
    if (!qdrant.requests.length) throw new Error('the store was not contacted');
    await click(s, '[data-testid="as-vector-row"] [data-testid="as-vector-delete"]');
    await confirm(s);
    await gone(s, '[data-testid="as-vector-row"]');
  });

  await s.step('uploads: allowed types and sizes reach every client', async () => {
    await openSection(s, 'files');
    await fill(s, 'as-uploads-allowedextensions', 'pdf, .TXT, md');
    await fill(s, 'as-uploads-maxfilesizemb', '25');
    await save(s, 'uploads');
    const st = await seed.call('GET', '/api/v1/admin/settings/uploads');
    if (JSON.stringify(st.allowedExtensions) !== '["pdf","txt","md"]' || st.maxFileSizeMb !== 25) throw new Error(JSON.stringify(st));
    const instance = await (await fetch(`${s.BASE}/api/v1/instance`)).json();
    if (instance.limits.maxUploadBytes !== 25 * 1024 * 1024) throw new Error(`instance limits ${JSON.stringify(instance.limits)}`);
    await shots(s, SHOTS, 'admin-settings-files');
    await axe(s, 'files');
  });

  await s.step('text extraction: the built-in engine passes its check; Tika needs an address', async () => {
    await click(s, '[data-testid="as-extraction-check"]');
    await waitFor(() => page.$eval('[data-testid="as-extraction-result"]', (r) => /OK/.test(r.innerText)).catch(() => false), { timeout: 30000, what: 'extraction ok' });
    await choose(s, 'as-extraction-engine', 'tika');
    await click(s, '[data-testid="as-extraction-save"]');
    await waitFor(async () => /needs its URL/.test((await fieldError(s, 'as-extraction-tikaurl')) || ''), { what: 'tika url' });
    await choose(s, 'as-extraction-engine', 'builtin');
    await fill(s, 'as-extraction-timeoutseconds', '120');
    await save(s, 'extraction');
    if ((await seed.call('GET', '/api/v1/admin/settings/extraction')).timeoutSeconds !== 120) throw new Error('timeout not saved');
  });
} catch (e) {
  await qdrant.close();
  await finish(s, e);
}
await qdrant.close();
await finish(s);
