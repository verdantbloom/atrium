// Atrium (message-render): runs Python in the browser with Pyodide (MPL-2.0, https://pyodide.org).
//
// This is a classic worker script inside the Python sandbox: a hidden `<iframe sandbox="allow-scripts">` (opaque
// origin: no cookies, no storage, no same-origin access to Atrium; see message-render-sandbox.js) starts a worker from
// a blob that imports this file. The worker has Atrium's CSP (inherited through the iframe), so it may import classic
// scripts from Atrium's origin and compile WebAssembly, and nothing else. Its own requests to Atrium's origin are
// cross-origin and carry no session: the model's code cannot use the user's account.
//
// Pyodide's own files come through the page: every `fetch` of a URL under the Pyodide base is sent over the message
// port, and the page answers with the bytes (it fetches only that folder, without credentials). One worker holds one
// interpreter with a namespace per session (a chat), so variables of one Run are there for the next. The page enforces
// the time limit by removing the iframe (which ends this worker).
//
// First message (from the iframe): {type: "port"} with a MessagePort; then on the port:
//   in:  {type: "init", base}  then  {type: "run", id, code, session, maxOutput}
//        {type: "asset", id, ok, status, contentType, body: ArrayBuffer, message}
//   out: {type: "ready"} | {type: "failed", message} | {type: "out", id, stream, text}
//        | {type: "done", id, status: "ok"|"error", result, error, images: [base64 png], truncated, durationMs}
//        | {type: "asset-request", id, url}
'use strict';

let port = null;
let base = null;
let pyodide = null;
let loading = null;
let current = null; // {id, used, max, truncated}

const HARNESS = `
import sys, io, base64, traceback
from pyodide.code import eval_code_async

_atrium_sessions = {}

async def _atrium_run(code, session):
    ns = _atrium_sessions.setdefault(session, {"__name__": "__main__"})
    try:
        value = await eval_code_async(code, ns, filename="<cell>")
        result = None if value is None else repr(value)
        error = None
    except BaseException as e:
        result = None
        tb = traceback.format_exception(type(e), e, e.__traceback__)
        # Drop the frames of this harness and of pyodide.code: show the user's code only.
        lines = [l for l in tb if "_pyodide" not in l and "pyodide/code.py" not in l and "<exec>" not in l]
        error = {"name": type(e).__name__, "message": str(e), "traceback": "".join(lines)}
    images = []
    plt = sys.modules.get("matplotlib.pyplot")
    if plt is not None:
        for num in plt.get_fignums():
            buf = io.BytesIO()
            plt.figure(num).savefig(buf, format="png", bbox_inches="tight")
            images.append(base64.b64encode(buf.getvalue()).decode("ascii"))
        plt.close("all")
    return {"result": result, "error": error, "images": images}
`;

// Pyodide's files, through the page.
const realFetch = self.fetch.bind(self);
const assets = new Map();
let assetSeq = 0;
self.fetch = function (input, init) {
  const url = typeof input === 'string' ? input : input instanceof URL ? input.href : input && input.url;
  if (!base || typeof url !== 'string' || !url.startsWith(base)) return realFetch(input, init);
  return new Promise((resolve, reject) => {
    const id = ++assetSeq;
    assets.set(id, { resolve, reject });
    port.postMessage({ type: 'asset-request', id, url });
  });
};

function onAsset(msg) {
  const wait = assets.get(msg.id);
  if (!wait) return;
  assets.delete(msg.id);
  if (!msg.ok) wait.reject(new TypeError(msg.message || 'Failed to fetch'));
  else wait.resolve(new Response(msg.body, { status: msg.status, headers: { 'Content-Type': msg.contentType || 'application/octet-stream' } }));
}

async function init() {
  self.__atriumPyodideAsmUrl = base + 'pyodide.asm.mjs';
  importScripts(base + 'pyodide.js', base + 'pyodide.asm.js');
  const py = await self.loadPyodide({
    indexURL: base,
    createPyodideModule: self.__atriumCreatePyodideModule,
    env: { MPLBACKEND: 'AGG' },
  });
  await py.runPythonAsync(HARNESS);
  return py;
}

function emit(stream, text) {
  if (!current) return;
  const left = current.max - current.used;
  if (left <= 0) {
    current.truncated = true;
    return;
  }
  const piece = text.length > left ? text.slice(0, left) : text;
  if (piece.length < text.length) current.truncated = true;
  current.used += piece.length;
  port.postMessage({ type: 'out', id: current.id, stream, text: piece });
}

async function run(msg) {
  await loading;
  if (!pyodide) return;
  const t0 = performance.now();
  current = { id: msg.id, used: 0, max: msg.maxOutput || 65536, truncated: false };
  let out;
  try {
    // Packages named by imports load from the same base (pyodide-lock.json); a missing one fails at the import.
    try {
      await pyodide.loadPackagesFromImports(msg.code, { messageCallback: () => {}, errorCallback: () => {} });
    } catch (_) {
      // reported by the import itself
    }
    const fn = pyodide.globals.get('_atrium_run');
    const proxy = await fn(msg.code, msg.session || 'default');
    out = proxy.toJs({ dict_converter: Object.fromEntries });
    proxy.destroy();
    fn.destroy();
  } catch (err) {
    out = { result: null, error: { name: 'Error', message: String((err && err.message) || err), traceback: '' }, images: [] };
  }
  if (out.error && out.error.traceback) emit('stderr', out.error.traceback);
  port.postMessage({
    type: 'done',
    id: msg.id,
    status: out.error ? 'error' : 'ok',
    result: out.result,
    error: out.error,
    images: out.images || [],
    truncated: current.truncated,
    durationMs: Math.round(performance.now() - t0),
  });
  current = null;
}

function onPortMessage(e) {
  const msg = e.data;
  if (msg.type === 'asset') return onAsset(msg);
  if (msg.type === 'run') return run(msg);
  if (msg.type === 'init' && !loading) {
    base = msg.base;
    loading = init().then(
      (py) => {
        pyodide = py;
        pyodide.setStdout({ batched: (s) => emit('stdout', s + '\n') });
        pyodide.setStderr({ batched: (s) => emit('stderr', s + '\n') });
        port.postMessage({ type: 'ready' });
      },
      (err) => port.postMessage({ type: 'failed', message: String((err && err.message) || err) }),
    );
  }
}

self.onmessage = (e) => {
  if (port || !e.data || e.data.type !== 'port' || !e.ports[0]) return;
  port = e.ports[0];
  port.onmessage = onPortMessage;
  self.onmessage = null;
};
