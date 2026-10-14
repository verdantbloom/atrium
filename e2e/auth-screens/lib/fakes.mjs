// Test doubles for the auth-screens e2e, on Node built-ins only and loopback only (the task's ports):
//
//   startOidc(port)   an OpenID Connect provider: discovery, authorize (signs in whoever `setUser` chose, at once),
//                     token (PKCE S256, client_secret_basic or _post), RS256 ID tokens with the nonce, JWKS, userinfo,
//                     end-session. Client `atrium-e2e` / `atrium-e2e-secret`.
//   startLdap(port)   a tiny LDAPv3 directory over plain TCP (simple bind, search with and/or/equality/present filters):
//                     service account cn=admin,dc=example,dc=org / adminpass; people under ou=people,dc=example,dc=org.
//
// Both record what they received (`requests`) so tests can check what the server sent. (Helpers, not tests: the
// folder has no *.mjs test files.)
import crypto from 'node:crypto';
import http from 'node:http';
import net from 'node:net';

export const OIDC_CLIENT = { id: 'atrium-e2e', secret: 'atrium-e2e-secret' };

const b64url = (buf) => Buffer.from(buf).toString('base64').replace(/=+$/, '').replace(/\+/g, '-').replace(/\//g, '_');

/** The OIDC provider on 127.0.0.1:`port`; `setUser({ sub, email, name, email_verified })` picks who signs in. */
export async function startOidc(port) {
  const issuer = `http://127.0.0.1:${port}`;
  const { privateKey, publicKey } = crypto.generateKeyPairSync('rsa', { modulusLength: 2048 });
  const jwk = { ...publicKey.export({ format: 'jwk' }), kid: 'e2e-1', use: 'sig', alg: 'RS256' };
  const codes = new Map();
  const requests = [];
  let user = { sub: 'oidc-alice', email: 'alice.sso@example.org', name: 'Alice Sso', email_verified: true };

  const sign = (claims) => {
    const head = b64url(JSON.stringify({ alg: 'RS256', typ: 'JWT', kid: jwk.kid }));
    const body = b64url(JSON.stringify(claims));
    const sig = crypto.createSign('RSA-SHA256').update(`${head}.${body}`).sign(privateKey);
    return `${head}.${body}.${b64url(sig)}`;
  };
  const readBody = (req) => new Promise((res) => {
    const parts = [];
    req.on('data', (c) => parts.push(c));
    req.on('end', () => res(Buffer.concat(parts).toString('utf8')));
  });
  const json = (res, status, obj) => {
    res.writeHead(status, { 'Content-Type': 'application/json', 'Cache-Control': 'no-store' });
    res.end(JSON.stringify(obj));
  };

  const server = http.createServer(async (req, res) => {
    const url = new URL(req.url, issuer);
    requests.push({ method: req.method, path: url.pathname, query: Object.fromEntries(url.searchParams) });
    if (url.pathname === '/.well-known/openid-configuration') {
      return json(res, 200, {
        issuer,
        authorization_endpoint: `${issuer}/authorize`,
        token_endpoint: `${issuer}/token`,
        userinfo_endpoint: `${issuer}/userinfo`,
        jwks_uri: `${issuer}/jwks`,
        end_session_endpoint: `${issuer}/logout`,
        response_types_supported: ['code'],
        subject_types_supported: ['public'],
        id_token_signing_alg_values_supported: ['RS256'],
        scopes_supported: ['openid', 'email', 'profile'],
        token_endpoint_auth_methods_supported: ['client_secret_basic', 'client_secret_post'],
        code_challenge_methods_supported: ['S256'],
        claims_supported: ['sub', 'email', 'email_verified', 'name'],
      });
    }
    if (url.pathname === '/jwks') return json(res, 200, { keys: [jwk] });
    if (url.pathname === '/authorize') {
      const q = url.searchParams;
      const redirect = q.get('redirect_uri');
      if (q.get('client_id') !== OIDC_CLIENT.id || !redirect) return json(res, 400, { error: 'invalid_request' });
      const code = b64url(crypto.randomBytes(24));
      codes.set(code, { user: { ...user }, nonce: q.get('nonce'), challenge: q.get('code_challenge'), method: q.get('code_challenge_method'), redirect });
      const to = new URL(redirect);
      to.searchParams.set('code', code);
      to.searchParams.set('state', q.get('state') || '');
      res.writeHead(302, { Location: to.toString() });
      return res.end();
    }
    if (url.pathname === '/token' && req.method === 'POST') {
      const form = new URLSearchParams(await readBody(req));
      let clientId = form.get('client_id');
      let secret = form.get('client_secret');
      const basic = /^Basic (.+)$/.exec(req.headers.authorization || '');
      if (basic) [clientId, secret] = Buffer.from(basic[1], 'base64').toString('utf8').split(':').map(decodeURIComponent);
      if (clientId !== OIDC_CLIENT.id || secret !== OIDC_CLIENT.secret) return json(res, 401, { error: 'invalid_client' });
      const entry = codes.get(form.get('code'));
      codes.delete(form.get('code'));
      if (!entry) return json(res, 400, { error: 'invalid_grant' });
      const verifier = form.get('code_verifier') || '';
      if (entry.method !== 'S256' || b64url(crypto.createHash('sha256').update(verifier).digest()) !== entry.challenge) {
        return json(res, 400, { error: 'invalid_grant', error_description: 'PKCE' });
      }
      const now = Math.floor(Date.now() / 1000);
      const idToken = sign({ iss: issuer, aud: OIDC_CLIENT.id, sub: entry.user.sub, iat: now, exp: now + 300, nonce: entry.nonce, sid: `sid-${entry.user.sub}`, ...entry.user });
      const access = b64url(crypto.randomBytes(24));
      codes.set(`access:${access}`, entry);
      return json(res, 200, { access_token: access, token_type: 'Bearer', expires_in: 300, id_token: idToken });
    }
    if (url.pathname === '/userinfo') {
      const token = /^Bearer (.+)$/.exec(req.headers.authorization || '')?.[1];
      const entry = codes.get(`access:${token}`);
      if (!entry) return json(res, 401, { error: 'invalid_token' });
      return json(res, 200, { sub: entry.user.sub, email: entry.user.email, email_verified: entry.user.email_verified, name: entry.user.name });
    }
    if (url.pathname === '/logout') {
      const back = url.searchParams.get('post_logout_redirect_uri');
      res.writeHead(back ? 302 : 200, back ? { Location: back } : { 'Content-Type': 'text/plain' });
      return res.end(back ? undefined : 'signed out');
    }
    json(res, 404, { error: 'not_found' });
  });
  await new Promise((ok, fail) => server.once('error', fail).listen(port, '127.0.0.1', ok));
  return {
    issuer,
    discoveryUrl: `${issuer}/.well-known/openid-configuration`,
    requests,
    setUser(u) {
      user = { email_verified: true, ...u };
    },
    close: () => new Promise((ok) => server.close(ok)),
  };
}

// ---------------------------------------------------------------------------------------------------- LDAP (BER)

/** A BER TLV with `tag` and `content` (a Buffer). */
function tlv(tag, content) {
  const n = content.length;
  let len;
  if (n < 0x80) len = Buffer.from([n]);
  else if (n < 0x100) len = Buffer.from([0x81, n]);
  else if (n < 0x10000) len = Buffer.from([0x82, n >> 8, n & 0xff]);
  else len = Buffer.from([0x83, n >> 16, (n >> 8) & 0xff, n & 0xff]);
  return Buffer.concat([Buffer.from([tag]), len, content]);
}
const octets = (s, tag = 0x04) => tlv(tag, Buffer.from(String(s), 'utf8'));
const integer = (v, tag = 0x02) => {
  const bytes = [];
  let x = v;
  do {
    bytes.unshift(x & 0xff);
    x >>= 8;
  } while (x > 0);
  if (bytes[0] & 0x80) bytes.unshift(0);
  return tlv(tag, Buffer.from(bytes));
};
const seq = (...parts) => tlv(0x30, Buffer.concat(parts));

/** Read one TLV at `pos`: `{ tag, start, end, next }` (content is buf[start:end]) or null if incomplete. */
function readTlv(buf, pos) {
  if (pos + 2 > buf.length) return null;
  const tag = buf[pos];
  let len = buf[pos + 1];
  let start = pos + 2;
  if (len & 0x80) {
    const n = len & 0x7f;
    if (start + n > buf.length) return null;
    len = 0;
    for (let i = 0; i < n; i++) len = (len << 8) | buf[start + i];
    start += n;
  }
  if (start + len > buf.length) return null;
  return { tag, start, end: start + len, next: start + len };
}
const children = (buf, t) => {
  const out = [];
  for (let p = t.start; p < t.end; ) {
    const c = readTlv(buf, p);
    out.push(c);
    p = c.next;
  }
  return out;
};
const str = (buf, t) => buf.subarray(t.start, t.end).toString('utf8');
const num = (buf, t) => {
  let v = 0;
  for (let i = t.start; i < t.end; i++) v = (v << 8) | buf[i];
  return v;
};

/** Directory entries: DN → attributes (arrays), with an optional `userPassword`. */
export const LDAP_PEOPLE = {
  alice: { uid: 'alice', password: 'alicepw', mail: 'alice@example.org', cn: 'Alice Directory' },
  bob: { uid: 'bob', password: 'bobpw', mail: 'bob@example.org', cn: 'Bob Directory' },
  nomail: { uid: 'nomail', password: 'nomailpw', cn: 'No Mail' },
};
export const LDAP_ADMIN = { dn: 'cn=admin,dc=example,dc=org', password: 'adminpass' };
export const LDAP_BASE = 'ou=people,dc=example,dc=org';

/** The LDAP directory on 127.0.0.1:`port`. */
export async function startLdap(port) {
  const entries = new Map();
  for (const p of Object.values(LDAP_PEOPLE)) {
    const attrs = { objectClass: ['inetOrgPerson', 'person'], uid: [p.uid], cn: [p.cn], ...(p.mail ? { mail: [p.mail] } : {}) };
    entries.set(`uid=${p.uid},${LDAP_BASE}`, { attrs, password: p.password });
  }
  const requests = [];
  const get = (e, name) => {
    const key = Object.keys(e.attrs).find((k) => k.toLowerCase() === String(name).toLowerCase());
    return key ? e.attrs[key] : null;
  };
  // Evaluate a filter TLV against an entry; also returns a printable form of it (escaped values stay as received).
  const matches = (buf, f, e) => {
    const kids = () => children(buf, f);
    switch (f.tag) {
      case 0xa0: return kids().every((c) => matches(buf, c, e));
      case 0xa1: return kids().some((c) => matches(buf, c, e));
      case 0xa2: return !matches(buf, kids()[0], e);
      case 0xa3: {
        const [d, v] = kids();
        const vals = get(e, str(buf, d)) || [];
        return vals.some((x) => x.toLowerCase() === str(buf, v).toLowerCase());
      }
      case 0x87: return !!get(e, str(buf, f));
      default: return false;
    }
  };
  const printFilter = (buf, f) => {
    const kids = () => children(buf, f).map((c) => printFilter(buf, c)).join('');
    switch (f.tag) {
      case 0xa0: return `(&${kids()})`;
      case 0xa1: return `(|${kids()})`;
      case 0xa2: return `(!${kids()})`;
      case 0xa3: {
        const [d, v] = children(buf, f);
        const raw = str(buf, v).replace(/[\\*()\0]/g, (ch) => `\\${ch.charCodeAt(0).toString(16).padStart(2, '0')}`);
        return `(${str(buf, d)}=${raw})`;
      }
      case 0x87: return `(${str(buf, f)}=*)`;
      default: return `(?${f.tag.toString(16)})`;
    }
  };
  const result = (tag, id, code, msg = '') => seq(integer(id), tlv(tag, Buffer.concat([integer(code, 0x0a), octets(''), octets(msg)])));

  const server = net.createServer((sock) => {
    let pending = Buffer.alloc(0);
    let bound = null;
    sock.on('data', (chunk) => {
      pending = Buffer.concat([pending, chunk]);
      for (;;) {
        const msg = readTlv(pending, 0);
        if (!msg) break;
        const buf = pending.subarray(0, msg.next);
        pending = pending.subarray(msg.next);
        const [idT, op] = children(buf, msg);
        const id = num(buf, idT);
        if (op.tag === 0x60) {
          const [, nameT, authT] = children(buf, op);
          const dn = str(buf, nameT);
          const pw = str(buf, authT);
          requests.push({ op: 'bind', dn });
          let ok = false;
          if (dn === '' && pw === '') ok = true;
          else if (dn.toLowerCase() === LDAP_ADMIN.dn && pw === LDAP_ADMIN.password) ok = true;
          else if (pw !== '' && entries.get(dn.toLowerCase())?.password === pw) ok = true;
          bound = ok ? dn : null;
          sock.write(result(0x61, id, ok ? 0 : 49, ok ? '' : 'Invalid credentials'));
        } else if (op.tag === 0x63) {
          const [baseT, , , , , , filterT] = children(buf, op);
          const base = str(buf, baseT).toLowerCase();
          const filter = printFilter(buf, filterT);
          requests.push({ op: 'search', base, filter, bound });
          for (const [dn, e] of entries) {
            if (!dn.endsWith(base) || !matches(buf, filterT, e)) continue;
            const attrs = Object.entries(e.attrs).map(([k, vs]) => seq(octets(k), tlv(0x31, Buffer.concat(vs.map((v) => octets(v))))));
            sock.write(seq(integer(id), tlv(0x64, Buffer.concat([octets(dn), seq(...attrs)]))));
          }
          sock.write(result(0x65, id, 0));
        } else if (op.tag === 0x42) {
          sock.end();
          return;
        } else if (op.tag === 0x77) {
          sock.write(seq(integer(id), tlv(0x78, Buffer.concat([integer(2, 0x0a), octets(''), octets('StartTLS is not offered')]))));
        } else {
          sock.write(result(0x61, id, 2, 'unsupported'));
        }
      }
    });
    sock.on('error', () => {});
  });
  await new Promise((ok, fail) => server.once('error', fail).listen(port, '127.0.0.1', ok));
  return { port, requests, close: () => new Promise((ok) => server.close(ok)) };
}
