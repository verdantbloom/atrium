// Atrium (message-render): runs Python in the browser with Pyodide (MPL-2.0, https://pyodide.org), off the main
// thread. Loaded as a module worker by features/messagerender/Pyodide.kt; one worker holds one interpreter with a
// namespace per session (a chat), so variables of one Run are there for the next. The page enforces the time limit by
// terminating the worker.
//
// Messages in:  {type: "init", base}  then  {type: "run", id, code, session, maxOutput}
// Messages out: {type: "ready"} | {type: "failed", message} | {type: "out", id, stream, text}
//               | {type: "done", id, status: "ok"|"error", result, error, images: [base64 png], truncated, durationMs}

let pyodide = null;
let loading = null;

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

async function init(base) {
  const { loadPyodide } = await import(new URL('pyodide.mjs', base).href);
  const py = await loadPyodide({ indexURL: base, env: { MPLBACKEND: 'AGG' } });
  await py.runPythonAsync(HARNESS);
  return py;
}

let current = null; // {id, used, max, truncated}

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
  postMessage({ type: 'out', id: current.id, stream, text: piece });
}

self.onmessage = async (e) => {
  const msg = e.data;
  if (msg.type === 'init') {
    if (!loading) {
      loading = init(msg.base).then(
        (py) => {
          pyodide = py;
          pyodide.setStdout({ batched: (s) => emit('stdout', s + '\n') });
          pyodide.setStderr({ batched: (s) => emit('stderr', s + '\n') });
          postMessage({ type: 'ready' });
        },
        (err) => postMessage({ type: 'failed', message: String((err && err.message) || err) }),
      );
    }
    return;
  }
  if (msg.type !== 'run') return;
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
    const run = pyodide.globals.get('_atrium_run');
    const proxy = await run(msg.code, msg.session || 'default');
    out = proxy.toJs({ dict_converter: Object.fromEntries });
    proxy.destroy();
    run.destroy();
  } catch (err) {
    out = { result: null, error: { name: 'Error', message: String((err && err.message) || err), traceback: '' }, images: [] };
  }
  if (out.error && out.error.traceback) emit('stderr', out.error.traceback);
  postMessage({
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
};
