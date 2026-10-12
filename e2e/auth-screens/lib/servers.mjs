// Extra servers for the auth-screens e2e: the fake identity provider (OIDC + LDAP) from harness/fakes/idp, and
// "variant" backends with their own boot environment (OAuth providers, trusted headers, no seeded admin) that the
// shared backend of scripts/e2e.sh can't have. Everything runs on loopback in the task's own port block:
//
//   base port P (scripts/e2e.sh's backend)   P+1 its mock LLM
//   P+2 fake IdP (HTTP)   P+3 fake LDAP   P+4 fake LDAPS   P+5 variant backend   P+6 its mock LLM
//
// Each start gets a fresh data dir; stop() kills by PID and removes it. Children are also killed on exit.
import { spawn } from 'node:child_process';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const HERE = path.dirname(fileURLToPath(import.meta.url));
const ATRIUM = path.resolve(HERE, '../../..');
const REPO = path.dirname(ATRIUM);
const BACKEND = process.env.ATRIUM_BACKEND || path.resolve(REPO, '../_shared/kotlin/build/install/owui-server');
const DIST = process.env.ATRIUM_DIST || path.join(ATRIUM, 'build/dist/js/productionExecutable');
const OWC = process.env.OWC || path.join(REPO, 'harness/target/release/owc');
const IDP = path.join(REPO, 'harness/fakes/idp/server.mjs');

export const ADMIN = {
  email: process.env.ATRIUM_ADMIN_EMAIL || 'admin@atrium.test',
  password: process.env.ATRIUM_ADMIN_PASSWORD || 'atrium-admin',
  name: process.env.ATRIUM_ADMIN_NAME || 'Admin',
};

/** The task's ports, derived from the base URL's port. */
export function ports(base) {
  const p = Number(new URL(base).port);
  return { base: p, idp: p + 2, ldap: p + 3, ldaps: p + 4, variant: p + 5, variantMock: p + 6 };
}

const children = new Set();
process.on('exit', () => {
  for (const c of children) {
    try {
      c.kill('SIGKILL');
    } catch {}
  }
});

const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

async function waitHttp(url, child, what, timeoutMs = 60000) {
  const t0 = Date.now();
  while (Date.now() - t0 < timeoutMs) {
    if (child.exitCode !== null) throw new Error(`${what} exited early (code ${child.exitCode})`);
    try {
      const r = await fetch(url);
      if (r.ok) return;
    } catch {}
    await sleep(250);
  }
  throw new Error(`${what} did not answer ${url} within ${timeoutMs} ms`);
}

function track(child, logFile) {
  children.add(child);
  const out = fs.openSync(logFile, 'a');
  child.stdout?.on('data', (d) => fs.writeSync(out, d));
  child.stderr?.on('data', (d) => fs.writeSync(out, d));
  child.on('exit', () => {
    children.delete(child);
    try {
      fs.closeSync(out);
    } catch {}
  });
}

async function kill(child) {
  if (!child || child.exitCode !== null) return;
  child.kill('SIGTERM');
  for (let i = 0; i < 30 && child.exitCode === null; i++) await sleep(100);
  if (child.exitCode === null) child.kill('SIGKILL');
}

/** The fake IdP: OIDC realm `/oidc` (client owui-oidc / oidc-secret) and an LDAP directory (alice/alicepw, ...). */
export async function startIdp(base) {
  const p = ports(base);
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'atrium-idp-'));
  const child = spawn(process.execPath, [IDP, String(p.idp), String(p.ldap), String(p.ldaps), '127.0.0.1'], { stdio: ['ignore', 'pipe', 'pipe'] });
  track(child, path.join(dir, 'idp.log'));
  const url = `http://127.0.0.1:${p.idp}`;
  await waitHttp(`${url}/health`, child, 'fake IdP');
  return {
    url,
    ldapPort: p.ldap,
    async stop() {
      await kill(child);
      fs.rmSync(dir, { recursive: true, force: true });
    },
  };
}

/**
 * A backend on the variant port with `env` added to the usual test environment (same as scripts/backend.sh) and its
 * own mock LLM. `seedAdmin: false` starts with no account at all (onboarding).
 */
export async function startVariant(base, env = {}, { seedAdmin = true } = {}) {
  const p = ports(base);
  if (!fs.existsSync(path.join(BACKEND, 'bin/owui-server'))) throw new Error(`no server at ${BACKEND}`);
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'atrium-variant-'));
  fs.mkdirSync(path.join(dir, 'data'));
  const mock = spawn(OWC, ['mock-llm', '--port', String(p.variantMock)], { stdio: ['ignore', 'pipe', 'pipe'] });
  track(mock, path.join(dir, 'mock.log'));
  const serverEnv = {
    PATH: process.env.PATH,
    HOME: dir,
    JAVA_HOME: process.env.JAVA_HOME || '',
    PORT: String(p.variant),
    HOST: '127.0.0.1',
    DATA_DIR: path.join(dir, 'data'),
    DATABASE_URL: `sqlite:///${path.join(dir, 'data/webui.db')}`,
    WEBUI_SECRET_KEY: 'atrium-test-secret',
    GLOBAL_LOG_LEVEL: 'WARNING',
    FRONTEND_BUILD_DIR: DIST,
    OPENAI_API_BASE_URLS: `http://127.0.0.1:${p.variantMock}/v1`,
    OPENAI_API_KEYS: 'mock',
    ENABLE_OLLAMA_API: 'false',
    ...(seedAdmin ? { WEBUI_ADMIN_EMAIL: ADMIN.email, WEBUI_ADMIN_PASSWORD: ADMIN.password, WEBUI_ADMIN_NAME: ADMIN.name } : {}),
    ...env,
  };
  if (!serverEnv.JAVA_HOME) delete serverEnv.JAVA_HOME;
  const server = spawn(path.join(BACKEND, 'bin/owui-server'), [], { env: serverEnv, stdio: ['ignore', 'pipe', 'pipe'] });
  track(server, path.join(dir, 'server.log'));
  const url = `http://127.0.0.1:${p.variant}`;
  try {
    await waitHttp(`${url}/health`, server, 'variant backend', 90000);
  } catch (err) {
    const log = fs.existsSync(path.join(dir, 'server.log')) ? fs.readFileSync(path.join(dir, 'server.log'), 'utf8').slice(-2000) : '';
    await kill(server);
    await kill(mock);
    throw new Error(`${err.message}\n${log}`);
  }
  return {
    base: url,
    async stop() {
      await kill(server);
      await kill(mock);
      fs.rmSync(dir, { recursive: true, force: true });
    },
  };
}

/** Admin config (`/api/v1/auths/admin/config`): read, change some keys, write back. Returns the previous values. */
export async function patchAdminConfig(api, base, token, changes) {
  const cur = await api(base, token, 'GET', '/api/v1/auths/admin/config');
  await api(base, token, 'POST', '/api/v1/auths/admin/config', { ...cur, ...changes });
  return Object.fromEntries(Object.keys(changes).map((k) => [k, cur[k]]));
}
