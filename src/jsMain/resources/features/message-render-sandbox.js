// Atrium (message-render): the Python sandbox's page. Loaded by a hidden `<iframe sandbox="allow-scripts" srcdoc=…>`
// that features/messagerender/Pyodide.kt adds to Atrium's page. The sandbox has an opaque origin: no cookies, no
// storage and no access to Atrium's page or its origin (its requests there are cross-origin and carry no session).
//
// It waits for the page's {type: "atrium-python", worker} message with a MessagePort, starts the worker
// (message-render-pyodide.js, imported by a blob so that the worker shares the sandbox's opaque origin) and hands it the
// port; from then on the page and the worker talk over the port. If the worker cannot start, it tells the page with
// {type: "atrium-python-failed", message}.
'use strict';

window.addEventListener('message', function start(e) {
  const msg = e.data;
  if (e.source !== window.parent || !msg || msg.type !== 'atrium-python' || !e.ports[0]) return;
  window.removeEventListener('message', start);
  const port = e.ports[0];
  const fail = (message) => window.parent.postMessage({ type: 'atrium-python-failed', message: String(message) }, '*');
  let worker;
  try {
    const boot = new Blob(['importScripts(' + JSON.stringify(String(msg.worker)) + ');'], { type: 'text/javascript' });
    worker = new Worker(URL.createObjectURL(boot));
  } catch (err) {
    fail((err && err.message) || err);
    return;
  }
  worker.onerror = (ev) => {
    ev.preventDefault();
    fail(ev.message || 'the Python worker could not start');
  };
  worker.postMessage({ type: 'port' }, [port]);
});
