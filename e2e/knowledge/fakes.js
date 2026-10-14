// Test doubles for the knowledge e2e (a .js module, so e2e.sh, which runs *.mjs, does not run it as a test).
import http from 'node:http';

/** Embeddings of `texts` from the mock LLM (`owc mock-llm`, OpenAI's `/embeddings`). */
export async function embed(mockBase, texts) {
  const r = await fetch(`${mockBase}/embeddings`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json', Authorization: 'Bearer mock' },
    body: JSON.stringify({ model: 'mock', input: texts }),
  });
  if (!r.ok) throw new Error(`mock embeddings: ${r.status}`);
  return (await r.json()).data.map((d) => d.embedding);
}

const cosine = (a, b) => {
  let dot = 0;
  let na = 0;
  let nb = 0;
  for (let i = 0; i < a.length; i++) {
    dot += a[i] * b[i];
    na += a[i] * a[i];
    nb += b[i] * b[i];
  }
  return na && nb ? dot / Math.sqrt(na * nb) : 0;
};

/**
 * A Qdrant-like vector store on an ephemeral port of 127.0.0.1 with the three calls atrium-server makes for external
 * bases (spec/features/knowledge.md rules 22–24): `GET /collections`, `GET /collections/{name}` (vector size) and
 * `POST /collections/{name}/points/search` (cosine over the stored vectors). `collections` maps a name to
 * `{ size, points: [{ vector, payload }] }`. `searches` records every search body.
 */
export async function fakeQdrant(collections) {
  const searches = [];
  const json = (res, status, body) => {
    res.writeHead(status, { 'Content-Type': 'application/json' });
    res.end(JSON.stringify(body));
  };
  const server = http.createServer((req, res) => {
    const chunks = [];
    req.on('data', (c) => chunks.push(c));
    req.on('end', () => {
      const u = new URL(req.url, 'http://x');
      const parts = u.pathname.split('/').filter(Boolean).map(decodeURIComponent);
      if (req.method === 'GET' && u.pathname === '/collections') {
        return json(res, 200, { status: 'ok', result: { collections: Object.keys(collections).map((name) => ({ name })) } });
      }
      const c = parts[0] === 'collections' ? collections[parts[1]] : null;
      if (!c) return json(res, 404, { status: { error: 'Not found: collection' } });
      if (req.method === 'GET' && parts.length === 2) {
        return json(res, 200, { status: 'ok', result: { points_count: c.points.length, config: { params: { vectors: { size: c.size, distance: 'Cosine' } } } } });
      }
      if (req.method === 'POST' && parts[2] === 'points' && parts[3] === 'search') {
        const body = JSON.parse(Buffer.concat(chunks).toString('utf8') || '{}');
        searches.push({ collection: parts[1], ...body });
        const q = Array.isArray(body.vector) ? body.vector : body.vector?.vector;
        const hits = c.points
          .map((p, i) => ({ id: i + 1, version: 0, score: cosine(q, p.vector), payload: p.payload }))
          .sort((a, b) => b.score - a.score)
          .slice(0, body.limit || 5);
        return json(res, 200, { status: 'ok', result: hits });
      }
      return json(res, 404, { status: { error: 'Not found' } });
    });
  });
  await new Promise((r) => server.listen(0, '127.0.0.1', r));
  const url = `http://127.0.0.1:${server.address().port}`;
  return { url, searches, close: () => new Promise((r) => server.close(() => r())) };
}
