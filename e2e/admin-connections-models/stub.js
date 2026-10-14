// A small local upstream for the connection tests (a .js module, so scripts/e2e.sh does not run it): Anthropic's and
// OpenAI Responses' model lists, bound to 127.0.0.1 on an ephemeral port. Every request is recorded.
import http from 'node:http';

export async function startStub() {
  const requests = [];
  const server = http.createServer((req, res) => {
    requests.push({ method: req.method, url: req.url, headers: req.headers });
    const json = (status, body) => {
      res.writeHead(status, { 'Content-Type': 'application/json' });
      res.end(JSON.stringify(body));
    };
    const url = new URL(req.url, 'http://stub');
    if (url.pathname === '/anthropic/v1/models') {
      if (req.headers['x-api-key'] !== 'sk-ant-good') return json(401, { type: 'error', error: { type: 'authentication_error', message: 'invalid x-api-key' } });
      return json(200, { data: [{ type: 'model', id: 'claude-test', display_name: 'Claude Test' }], has_more: false, first_id: 'claude-test', last_id: 'claude-test' });
    }
    if (url.pathname === '/responses/models') {
      return json(200, { object: 'list', data: [{ id: 'resp-1', object: 'model' }, { id: 'bad id', object: 'model' }] });
    }
    json(404, { error: 'not found' });
  });
  await new Promise((r) => server.listen(0, '127.0.0.1', r));
  const base = `http://127.0.0.1:${server.address().port}`;
  return { base, requests, close: () => new Promise((r) => server.close(r)) };
}
