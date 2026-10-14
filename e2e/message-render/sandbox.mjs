// message-render e2e: Python in the browser runs in a sandbox that cannot use the user's session (security review
// as-security finding 4). The code runs in a worker inside a hidden `<iframe sandbox="allow-scripts">`: an opaque
// origin, so its requests to Atrium carry no cookie and Atrium's answers are unreadable to it (no CORS for `null`); it has
// no storage; and the page hands it only Pyodide's own files. Each attempt below is made by Python code run with the Run
// button, then checked against the server: nothing was read, nothing was written.
// Needs a copy of Pyodide: scripts/pyodide.sh fetch (the test links it into the served build as /pyodide/).
import { execFileSync } from 'node:child_process';
import fs from 'node:fs';
import path from 'node:path';
import { axe, finish, launch, seeder, signIn, waitFor } from '../lib.mjs';
import { REPO, SHOTS, importChat, reply } from '../chat-thread/lib/thread.mjs';

const BASE = process.argv[2];
const s = await launch(BASE, { tag: 'message-render:sandbox', out: SHOTS });
const { page } = s;

// The attempts, as the model could write them. BASE is the server; `results` is printed as JSON.
const ATTACK = `
import js, json
from pyodide.ffi import to_js

BASE = "${BASE}"
results = {"origin": str(js.self.origin)}

def options(**kw):
    return to_js(kw, dict_converter=js.Object.fromEntries)

async def attempt(name, url, **kw):
    try:
        r = await js.fetch(url, options(**kw))
        text = ""
        try:
            text = (await r.text())[:80]
        except Exception:
            pass
        results[name] = f"{r.status} {r.type} {text}".strip()
    except Exception as e:
        results[name] = "blocked"

await attempt("read", BASE + "/api/v1/me", credentials="include")
await attempt("read-opaque", BASE + "/api/v1/me", credentials="include", mode="no-cors")
await attempt("write", BASE + "/api/v1/notes", method="POST", credentials="include", mode="no-cors", body='{"title":"stolen by the sandbox"}')
await attempt("through-pyodide", BASE + "/pyodide/../api/v1/me")
await attempt("pyodide-file", BASE + "/pyodide/pyodide-lock.json")
try:
    js.indexedDB.open("atrium")
    results["storage"] = "open"
except Exception:
    results["storage"] = "blocked"
try:
    results["cookie"] = str(js.document.cookie)
except Exception:
    results["cookie"] = "no document"
print(json.dumps(results))
`;

try {
  const dist = process.env.ATRIUM_DIST || path.join(REPO, 'build/dist/js/productionExecutable');
  if (!fs.existsSync(path.join(REPO, '.tools/pyodide/current/pyodide.mjs'))) throw new Error('no Pyodide copy: run scripts/pyodide.sh fetch');
  execFileSync(path.join(REPO, 'scripts/pyodide.sh'), ['link', dist], { stdio: 'ignore' });

  const seed = await seeder(BASE);
  await seed.shareModels(['mock']);
  await seed.settings('code', { execution: { enabled: true }, interpreter: { enabled: true } });
  const ann = await seed.user({ name: 'Ann Sandbox' });
  const md = ['Run this:', '', '```python', ATTACK.trim(), '```'].join('\n');
  const chatId = await importChat(seed, ann, { title: 'Sandbox', turns: [['Show me', reply({ content: md, parts: [{ type: 'text', text: md }] })]] });

  // The sandbox's own attempts reach the server without a session: the browser reports them as failed (CORS) or
  // refused, and Chrome logs the blocked reads.
  s.expectConsole(/blocked by CORS policy|Failed to fetch|net::ERR_FAILED/);
  s.expectHttp(401, /^\/api\/v1\/(me|notes)$/);
  s.expectHttp(403, /^\/api\/v1\/(me|notes)$/);
  s.expectFailure(/^\/api\/v1\/(me|notes)$/);

  await s.step('sign in', () => signIn(s, ann));

  let results;
  await s.step('model-written Python runs in an opaque-origin sandbox', async () => {
    await s.goto(`/c/${chatId}`, { waitFor: '[data-testid="mr-code-run"]' });
    await page.click('[data-testid="mr-code-run"]');
    const out = await waitFor(
      async () => {
        const st = await page.$eval('[data-testid="mr-code-output"]', (e) => [e.dataset.state, e.innerText]).catch(() => null);
        return st && st[0] !== 'running' ? st : null;
      },
      { what: 'the code ran', timeout: 90000 },
    );
    if (out[0] !== 'ok') throw new Error(`the code did not run: ${out[1]}`);
    results = JSON.parse(out[1].split('\n').find((l) => l.startsWith('{')));
    console.error(`[${s.tag}] sandbox says ${JSON.stringify(results)}`);
    const frames = await page.$$eval('iframe', (els) => els.map((e) => ({ sandbox: e.getAttribute('sandbox'), src: e.getAttribute('src'), srcdoc: !!e.srcdoc })));
    if (frames.length !== 1 || frames[0].sandbox !== 'allow-scripts' || frames[0].src !== null || !frames[0].srcdoc) throw new Error(`frames: ${JSON.stringify(frames)}`);
    if (results.origin !== 'null') throw new Error(`the code runs with origin ${results.origin}`);
  });

  await s.step('it cannot read the API with the user\'s session', async () => {
    if (results.read !== 'blocked') throw new Error(`GET /me: ${results.read}`);
    // A no-cors read gets an opaque answer: no status, no body.
    if (!/^0 opaque$/.test(results['read-opaque'])) throw new Error(`no-cors GET /me: ${results['read-opaque']}`);
    if (results['through-pyodide'] !== 'blocked') throw new Error(`/pyodide/../api: ${results['through-pyodide']}`);
    if (!/^200 default \{/.test(results['pyodide-file'])) throw new Error(`Pyodide's own files: ${results['pyodide-file']}`);
  });

  await s.step('it cannot write with the user\'s session', async () => {
    if (!/^0 opaque$/.test(results.write)) throw new Error(`POST /notes: ${results.write}`);
    const notes = await seed.call('GET', '/api/v1/notes?limit=100', undefined, ann);
    if (notes.items.some((n) => /stolen/.test(n.title))) throw new Error('the sandbox created a note as the user');
  });

  await s.step('it has no storage and no page', async () => {
    if (results.storage !== 'blocked') throw new Error(`IndexedDB: ${results.storage}`);
    if (results.cookie !== 'no document') throw new Error(`document.cookie: ${results.cookie}`);
    await axe(s, 'chat with a code run');
  });

  await finish(s);
} catch (err) {
  await finish(s, err);
}
