// Shared helpers of the security suite: XSS traps, a DOM scan for anything executable, a fake "attacker" host.
import { waitFor, sleep, api } from '../../lib.mjs';

export const SHOTS = process.env.ATRIUM_SHOTS || new URL('../../../../reports/atrium-security', import.meta.url).pathname;

/** The attacker's host. Requests to it never leave the browser: `interceptExfil` answers them and records them. */
export const EXFIL = 'https://exfil.atrium.test';

// 1×1 teal PNG
const PIXEL = 'iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAIAAACQd1PeAAAADElEQVR4nGNw2X4HAAMCAZyOcpSJAAAAAElFTkSuQmCC';

/**
 * Every payload calls `__pwn(label)` when it runs. Arm the trap on every new document (before the app's scripts):
 * `__pwn`, `alert`, `confirm` and `prompt` record instead of acting, and CSP violations are collected too.
 */
export async function armTraps(page) {
  await page.evaluateOnNewDocument(() => {
    window.__pwned = [];
    window.__csp = [];
    window.__pwn = (n) => window.__pwned.push(String(n));
    window.alert = window.confirm = window.prompt = (m) => window.__pwned.push(`dialog:${m}`);
    document.addEventListener('securitypolicyviolation', (e) => window.__csp.push(`${e.violatedDirective} ${e.blockedURI}`));
  });
}

/**
 * Nothing ran and nothing executable is in the page: no trapped call, no CSP violation, no inline handler attribute,
 * no `javascript:`/`data:text` URL, no form or input inside rendered content, no same-origin iframe.
 */
export async function assertClean(s, label) {
  const r = await s.page.evaluate(() => {
    const issues = [];
    for (const el of document.querySelectorAll('*')) {
      for (const a of el.attributes) {
        const name = a.name.toLowerCase();
        const value = a.value.toLowerCase().replace(/[\s\u0000-\u001f]/g, '');
        if (name.startsWith('on')) issues.push(`${el.tagName}[${name}]`);
        if (['href', 'src', 'xlink:href', 'action', 'formaction', 'data', 'srcdoc'].includes(name) && /^(javascript|vbscript|data:text)/.test(value)) {
          issues.push(`${el.tagName}[${name}=${value.slice(0, 40)}]`);
        }
      }
    }
    for (const el of document.querySelectorAll('.message-render-md *, .notes-preview *, [data-testid^="banner-"] *, .message-render-plain *')) {
      if (/^(SCRIPT|STYLE|FORM|INPUT|TEXTAREA|IFRAME|OBJECT|EMBED|BASE|META|LINK)$/.test(el.tagName)) issues.push(`<${el.tagName.toLowerCase()}> in rendered content`);
    }
    for (const f of document.querySelectorAll('iframe')) {
      const sandbox = f.getAttribute('sandbox');
      if (sandbox === null || /allow-same-origin/.test(sandbox) || /allow-top-navigation/.test(sandbox)) issues.push(`iframe sandbox=${sandbox}`);
    }
    for (const a of document.querySelectorAll('a[target="_blank"]')) {
      if (!/noopener/.test(a.rel)) issues.push(`a[target=_blank] without noopener: ${a.href}`);
    }
    return { pwned: window.__pwned || [], csp: window.__csp || [], issues, cookie: typeof window.cookie, body: typeof document.body.nodeName };
  });
  const bad = [...r.pwned.map((p) => `ran: ${p}`), ...r.csp.map((c) => `CSP violation: ${c}`), ...r.issues];
  // DOM clobbering: a named element must not replace globals.
  if (r.cookie !== 'undefined') bad.push(`window.cookie is ${r.cookie}`);
  if (bad.length) throw new Error(`${label}: ${bad.join('; ')}`);
}

/**
 * Answer every request to EXFIL with a 1×1 PNG (CDP Fetch, only for that host) and record its URL. Returns the list
 * of URLs requested so far (live).
 */
export async function interceptExfil(page) {
  const seen = [];
  const cdp = await page.createCDPSession();
  await cdp.send('Fetch.enable', { patterns: [{ urlPattern: `${EXFIL}/*` }] });
  cdp.on('Fetch.requestPaused', async (e) => {
    seen.push(e.request.url);
    await cdp
      .send('Fetch.fulfillRequest', {
        requestId: e.requestId,
        responseCode: 200,
        responseHeaders: [{ name: 'Content-Type', value: 'image/png' }, { name: 'Access-Control-Allow-Origin', value: '*' }],
        body: PIXEL,
      })
      .catch(() => {});
  });
  return seen;
}

/** Make `mock-echo` (replies with the request body it got) a model of the mock connection. */
export async function enableEchoModel(base, token) {
  const cfg = await api(base, token, 'GET', '/openai/config');
  await api(base, token, 'POST', '/openai/config/update', {
    ENABLE_OPENAI_API: true,
    OPENAI_API_BASE_URLS: cfg.OPENAI_API_BASE_URLS,
    OPENAI_API_KEYS: cfg.OPENAI_API_KEYS,
    OPENAI_API_CONFIGS: { 0: { model_ids: ['mock', 'mock-reasoner', 'mock-tools', 'mock-echo'] } },
  });
  await waitFor(async () => (await api(base, token, 'GET', '/api/models')).data.some((m) => m.id === 'mock-echo'), { what: 'mock-echo listed' });
}

/**
 * A stored chat (one user turn, one assistant turn) in the shape of contract/streaming.md. `user` is the user turn's
 * text or extra fields (`{ content, files }`); `assistant` the assistant turn's fields.
 */
export function chatBody(title, user, assistant, model = 'mock') {
  const now = Math.floor(Date.now() / 1000);
  const u = typeof user === 'string' ? { content: user } : user;
  return {
    chat: {
      title,
      models: [model],
      history: {
        currentId: 'a1',
        messages: {
          u1: { id: 'u1', parentId: null, childrenIds: ['a1'], role: 'user', timestamp: now - 60, models: [model], ...u },
          a1: { id: 'a1', parentId: 'u1', childrenIds: [], role: 'assistant', model, modelIdx: 0, done: true, timestamp: now - 50, ...assistant },
        },
      },
      messages: [],
      tags: [],
      files: [],
      timestamp: Date.now(),
    },
  };
}

/** Sign in through /auth with `redirect` (or none) and wait for the shell. */
export async function signInVia(s, query, user) {
  await s.goto(`/auth${query}`, { waitFor: '#email' });
  await s.page.type('#email', user.email);
  await s.page.type('#password', user.password);
  await s.navigating(async () => {
    await s.page.click('[data-testid="auth-submit"]');
    await s.page.waitForSelector('[data-testid="sidebar"], [data-testid="pending-screen"]', { visible: true, timeout: 20000 });
  });
  await s.idle();
}

/** Upload a file from Node as `token`'s user (multipart; `type` is the claimed MIME type). */
export async function upload(base, token, name, content, type) {
  const form = new FormData();
  form.append('file', new Blob([content], { type }), name);
  const r = await fetch(`${base}/api/v1/files/?process=false`, { method: 'POST', headers: { Authorization: `Bearer ${token}` }, body: form });
  if (!r.ok) throw new Error(`upload ${name}: ${r.status} ${await r.text()}`);
  return r.json();
}

export { sleep };
