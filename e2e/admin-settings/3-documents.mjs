// Admin › Settings › Documents (embedding, chunks and validation, hybrid search, uploads, reindex) and Web search
// (provider, required keys, results, domain list; the server's whole web block is kept).
import { launch, signIn, shots, axe, noSidewaysScroll, apiToken, finish, sleep } from '../lib.mjs';
import { SHOTS, expectText, expectToast, openSection, fill, setToggle, choose, activate, saveForm, saveRejected, apiWait, scrollTo, apiOf } from './helpers.js';

const base = process.argv[2];
const mockUrl = `http://127.0.0.1:${Number(new URL(base).port) + 1}/v1`;
const s = await launch(base, { tag: 'admin-settings:documents', out: SHOTS });
const { page } = s;
const EMB = '[data-testid="as-embedding-form"]';
const DOCS = '[data-testid="as-documents-form"]';
const WEB = '[data-testid="as-web-form"]';

let err;
let call;
let embBefore;
let ragBefore;
try {
  call = apiOf(base, await apiToken(base));
  embBefore = await call('GET', '/api/v1/retrieval/embedding');
  ragBefore = await call('GET', '/api/v1/retrieval/config');
  const rag = () => call('GET', '/api/v1/retrieval/config');

  await s.step('sign in and open Documents', async () => {
    await signIn(s);
    await openSection(s, 'documents');
    await expectText(s, /Embedding/);
    await expectText(s, /Reindex knowledge/);
  });

  await s.step('embedding: an OpenAI-compatible engine needs a URL; save with the local mock', async () => {
    await choose(s, EMB, 'Engine', 'openai');
    await page.waitForSelector('#as-embedding-openai_config-url', { visible: true });
    await fill(s, '#as-embedding-openai_config-url', 'localhost:1');
    await fill(s, '#as-embedding-rag_embedding_model', 'mock-embed');
    await saveRejected(s, 'embedding', '#as-embedding-openai_config-url', /full URL/);
    await fill(s, '#as-embedding-openai_config-url', mockUrl);
    await fill(s, '#as-embedding-openai_config-key', 'mock');
    await fill(s, '#as-embedding-rag_embedding_batch_size', '8');
    await saveForm(s, 'embedding');
    await expectToast(s, /Reindex your knowledge/);
    const e = await apiWait(() => call('GET', '/api/v1/retrieval/embedding'), (x) => x.RAG_EMBEDDING_ENGINE === 'openai', 'embedding saved');
    if (e.RAG_EMBEDDING_MODEL !== 'mock-embed' || e.openai_config.url !== mockUrl || e.RAG_EMBEDDING_BATCH_SIZE !== 8) throw new Error(JSON.stringify(e));
  });

  await s.step('chunks: overlap must be smaller than the size, numbers are checked', async () => {
    await scrollTo(s, DOCS);
    await fill(s, '#as-documents-chunk_size', '500');
    await fill(s, '#as-documents-chunk_overlap', '600');
    await saveRejected(s, 'documents', '#as-documents-chunk_overlap', /smaller than the chunk size/);
    await fill(s, '#as-documents-chunk_overlap', 'abc');
    await saveRejected(s, 'documents', '#as-documents-chunk_overlap', /whole number/);
    if ((await rag()).CHUNK_SIZE !== ragBefore.CHUNK_SIZE) throw new Error('an invalid form was sent');
  });

  await s.step('search, chunks and uploads save (only what changed is sent)', async () => {
    let sent = null;
    const onReq = (r) => {
      if (r.url().endsWith('/api/v1/retrieval/config/update') && r.method() === 'POST') sent = JSON.parse(r.postData());
    };
    page.on('request', onReq);
    await fill(s, '#as-documents-chunk_overlap', '50');
    await fill(s, '#as-documents-top_k', '5');
    await fill(s, '#as-documents-file_max_size', '10');
    await fill(s, '#as-documents-allowed_file_extensions', 'pdf, .MD, txt');
    await saveForm(s, 'documents');
    page.off('request', onReq);
    const keys = Object.keys(sent || {}).sort().join();
    if (keys !== 'ALLOWED_FILE_EXTENSIONS,CHUNK_OVERLAP,CHUNK_SIZE,FILE_MAX_SIZE,TOP_K') throw new Error(`sent ${keys}`);
    const c = await apiWait(rag, (x) => x.TOP_K === 5 && x.CHUNK_SIZE === 500 && x.CHUNK_OVERLAP === 50, 'documents saved');
    if (JSON.stringify(c.ALLOWED_FILE_EXTENSIONS) !== '["pdf","md","txt"]' || c.FILE_MAX_SIZE !== 10) throw new Error(JSON.stringify(c));
    if (JSON.stringify(c.web) !== JSON.stringify(ragBefore.web)) throw new Error('web settings changed');
    // the form shows the saved list as a line again
    await openSection(s, 'documents');
    const ext = await page.$eval('#as-documents-allowed_file_extensions', (e) => e.value);
    if (ext !== 'pdf, md, txt') throw new Error(`extensions shown as "${ext}"`);
  });

  await s.step('clearing a limit removes it', async () => {
    await scrollTo(s, '#as-documents-file_max_size');
    await fill(s, '#as-documents-file_max_size', '');
    await saveForm(s, 'documents');
    await apiWait(rag, (x) => x.FILE_MAX_SIZE === null && x.TOP_K === 5, 'limit removed');
  });

  await s.step('hybrid search with an external reranker', async () => {
    await scrollTo(s, DOCS);
    await setToggle(s, DOCS, 'Hybrid search', true);
    await choose(s, DOCS, 'Reranker', 'external');
    await page.waitForSelector('#as-documents-rag_external_reranker_url', { visible: true });
    await saveRejected(s, 'documents', '#as-documents-rag_external_reranker_url', /Enter a URL/);
    await fill(s, '#as-documents-rag_external_reranker_url', `http://127.0.0.1:${Number(new URL(base).port) + 9}/v1/rerank`);
    await fill(s, '#as-documents-rag_reranking_model', 'rr-1');
    await fill(s, '#as-documents-relevance_threshold', '0.2');
    await saveForm(s, 'documents');
    await apiWait(rag, (x) => x.ENABLE_RAG_HYBRID_SEARCH === true && x.RAG_RERANKING_ENGINE === 'external' && x.RELEVANCE_THRESHOLD === 0.2, 'hybrid saved');
    await shots(s, SHOTS, 'documents-hybrid', { prepare: async () => { await page.waitForSelector(DOCS, { visible: true }); await scrollTo(s, '#as-documents-rag_reranking_model'); } });
  });

  await s.step('reindex all knowledge', async () => {
    await openSection(s, 'documents');
    await scrollTo(s, '[data-testid="as-reindex"]');
    let posted = false;
    const onReq = (r) => {
      if (r.url().endsWith('/api/v1/knowledge/reindex') && r.method() === 'POST') posted = true;
    };
    page.on('request', onReq);
    await activate(s, '[data-testid="as-reindex-start"]');
    await page.waitForSelector('[data-testid="confirm-dialog-confirm"]', { visible: true });
    await expectText(s, /Reindex all knowledge\?/);
    await activate(s, '[data-testid="confirm-dialog-confirm"]');
    await expectToast(s, /Knowledge reindexed/);
    page.off('request', onReq);
    if (!posted) throw new Error('no reindex request');
  });

  await s.step('documents: screenshots, accessibility, no sideways scroll', async () => {
    await openSection(s, 'documents');
    await shots(s, SHOTS, 'documents');
    await openSection(s, 'documents');
    await axe(s, 'documents');
    await noSidewaysScroll(s, 'documents');
  });

  await s.step('web search: a provider and its required settings are asked for', async () => {
    await openSection(s, 'web');
    await setToggle(s, WEB, 'Web search', true);
    await saveRejected(s, 'web', null);
    await expectText(s, /Choose a provider, or turn web search off/);
    await choose(s, WEB, 'Provider', 'external');
    await page.waitForSelector('#as-web-web-external_web_search_url', { visible: true });
    await saveRejected(s, 'web', '#as-web-web-external_web_search_url', /Search URL is required/);
    await fill(s, '#as-web-web-web_search_result_count', '0');
    await saveRejected(s, 'web', '#as-web-web-web_search_result_count', /1 or more/);
    if ((await rag()).web.ENABLE_WEB_SEARCH) throw new Error('an invalid form was sent');
  });

  await s.step('web search: save; every other web setting is kept', async () => {
    await fill(s, '#as-web-web-external_web_search_url', `http://127.0.0.1:${Number(new URL(base).port) + 9}/search`);
    await fill(s, '#as-web-web-external_web_search_api_key', 'search-key');
    await fill(s, '#as-web-web-web_search_result_count', '5');
    await fill(s, '#as-web-web-web_search_domain_filter_list', 'wikipedia.org, !example.com');
    await saveForm(s, 'web');
    const c = await apiWait(rag, (x) => x.web.ENABLE_WEB_SEARCH === true && x.web.WEB_SEARCH_ENGINE === 'external', 'web saved');
    const w = c.web;
    if (w.WEB_SEARCH_RESULT_COUNT !== 5 || w.EXTERNAL_WEB_SEARCH_API_KEY !== 'search-key') throw new Error(JSON.stringify(w).slice(0, 300));
    if (JSON.stringify(w.WEB_SEARCH_DOMAIN_FILTER_LIST) !== '["wikipedia.org","!example.com"]') throw new Error('domain list');
    for (const k of ['SEARXNG_LANGUAGE', 'YOUTUBE_LOADER_LANGUAGE', 'PLAYWRIGHT_TIMEOUT', 'WEB_SEARCH_CONFIRMATION_CONTENT']) {
      if (JSON.stringify(w[k]) !== JSON.stringify(ragBefore.web[k])) throw new Error(`${k} changed`);
    }
    if (c.TOP_K !== 5) throw new Error('document settings changed');
    await apiWait(async () => (await (await fetch(`${base}/api/config`, { headers: { Authorization: `Bearer ${await apiToken(base)}` } })).json()).features, (f) => f.enable_web_search === true, 'public config');
  });

  await s.step('web search: screenshots, accessibility, no sideways scroll', async () => {
    await openSection(s, 'web');
    await shots(s, SHOTS, 'web-search');
    await openSection(s, 'web');
    await axe(s, 'web-search');
    await noSidewaysScroll(s, 'web-search');
    await sleep(50);
  });
} catch (e) {
  err = e;
} finally {
  try {
    if (embBefore) {
      const { status, ...emb } = embBefore;
      await call('POST', '/api/v1/retrieval/embedding/update', emb);
    }
    if (ragBefore) {
      const keys = ['TOP_K', 'CHUNK_SIZE', 'CHUNK_OVERLAP', 'FILE_MAX_SIZE', 'ALLOWED_FILE_EXTENSIONS', 'ENABLE_RAG_HYBRID_SEARCH', 'RAG_RERANKING_ENGINE', 'RAG_RERANKING_MODEL', 'RAG_EXTERNAL_RERANKER_URL', 'RELEVANCE_THRESHOLD'];
      // null means "unchanged" in this partial update: a cleared limit is sent as ""
      await call('POST', '/api/v1/retrieval/config/update', { ...Object.fromEntries(keys.map((k) => [k, ragBefore[k] ?? ''])), web: ragBefore.web });
    }
  } catch (e) {
    console.error(`[admin-settings:documents] cleanup failed: ${e}`);
  }
}
await finish(s, err);
