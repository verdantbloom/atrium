// Browser-level checks on every screen of Atrium (not a journey: the data is seeded through the API).
//
// For each screen: load it by its URL (deep link), wait until it has settled, then
//   - screenshots at 1440×900, 768×1024 and 390×844 (`<screen>-<size>.png` in ATRIUM_SHOTS),
//   - axe (serious/critical = failure) at 1440 and on the phone,
//   - no sideways scroll from 320 to 1440 px,
//   - headings: the page has an h1 and the shell's top bar has none (one page title, not two).
// Any console error, page error, failed request or unexpected HTTP error fails the run (lib.mjs).
//
// Screens: sign-in, pending approval, shared chat (signed out), new chat, a chat with rich replies, temporary chat,
// archived chats, notes list + editor, images, workspace index, models list/new/editor, knowledge list/detail,
// prompts list/new/editor, skills list/new/editor, tools, every settings tab (dialog), every admin tab and admin
// settings section, licences, component kit, 404, phone drawer.
import { randomUUID } from 'node:crypto';
import { ADMIN, SIZES_3, api, apiToken, axe, finish, launch, noSidewaysScroll, shots, signIn, signOut, sleep, waitFor } from '../lib.mjs';

const BASE = process.argv[2];
// Its own folder (ATRIUM_SCREENS), not the journeys' ATRIUM_SHOTS: one picture per screen and size.
const OUT = process.env.ATRIUM_SCREENS || new URL('../../../reports/atrium-integrate/screens', import.meta.url).pathname;
const s = await launch(BASE, { tag: 'screens', out: OUT });
const { page } = s;
const token = await apiToken(BASE);
const USER = { email: 'casey@atrium.test', password: 'casey-pass-1', name: 'Casey Lin' };
const PENDING = { email: 'pat@atrium.test', password: 'pat-pass-1', name: 'Pat Doe' };
const ids = {};
/** SCREENS=<regex> checks only the matching screens (for iterating; the sign-in steps still run). */
const only = process.env.SCREENS ? new RegExp(process.env.SCREENS) : null;

/** Wait until the page has settled: no requests in flight, no skeletons or spinners on screen. */
async function settle({ spinners = true } = {}) {
  await s.idle();
  if (spinners) await waitFor(
    () =>
      page.evaluate(() => {
        const busy = [...document.querySelectorAll('.ui-skeleton, .ui-spinner')].filter((e) => e.offsetParent !== null && !e.closest('[aria-hidden="true"]'));
        return busy.length === 0;
      }),
    { timeout: 15000, what: 'skeletons and spinners to go' },
  );
  await sleep(250); // kit fades (modals ~180 ms)
}

async function headings(name) {
  const h = await page.evaluate(() => ({
    h1: [...document.querySelectorAll('h1')].filter((e) => e.offsetParent !== null).map((e) => e.textContent.trim()),
    top: document.querySelectorAll('.shell-topbar h1').length,
  }));
  if (h.top) s.problems.push({ step: name, what: 'the top bar has an h1' });
  if (!h.h1.length) s.problems.push({ step: name, what: 'no h1 on the page' });
}

/**
 * Check one screen. `open()` loads it (default: `s.goto(path)`); it runs again after each viewport switch that
 * reloads the page (to and from the phone) so dialogs opened by a click come back.
 */
async function screen(name, path, { ready, open, h1 = true, sideways = true, spinners = true } = {}) {
  if (only && !only.test(name)) return;
  // A screen that fails is recorded and the sweep goes on (the run still fails at the end).
  await s.step(`screen ${name}`, async () => {
    const load = async () => {
      if (open) await open();
      else await s.goto(path, ready ? { waitFor: ready } : {});
      if (ready) await page.waitForSelector(ready, { visible: true });
      await settle({ spinners });
    };
    await load();
    if (h1) await headings(name);
    await axe(s, `${name} 1440`);
    if (sideways) await noSidewaysScroll(s, name);
    await load();
    await shots(s, OUT, name, {
      sizes: SIZES_3,
      prepare: async (size) => {
        if (size !== '768') await load();
        else await settle({ spinners });
        if (size === '390') await axe(s, `${name} 390`);
      },
    });
  }).catch((err) => s.problems.push({ step: name, what: `failed: ${String(err.message || err).split('\n')[0]}` }));
}

/** A file uploaded through the API (multipart). */
async function upload(tok, name, text) {
  const fd = new FormData();
  fd.append('file', new Blob([text], { type: 'text/plain' }), name);
  const r = await fetch(`${BASE}/api/v1/files/`, { method: 'POST', headers: { Authorization: `Bearer ${tok}` }, body: fd });
  if (!r.ok) throw new Error(`upload ${r.status} ${await r.text()}`);
  return r.json();
}

function richHistory() {
  const t0 = Math.floor(Date.now() / 1000) - 600;
  const u1 = randomUUID();
  const a1 = randomUUID();
  const u2 = randomUUID();
  const a2 = randomUUID();
  const messages = {
    [u1]: { id: u1, parentId: null, childrenIds: [a1], role: 'user', content: 'How do I read a file line by line, and what does it cost?', timestamp: t0, models: ['mock'] },
    [a1]: {
      id: a1,
      parentId: u1,
      childrenIds: [u2],
      role: 'assistant',
      model: 'mock',
      done: true,
      timestamp: t0 + 2,
      content:
        '## Reading lines\n\nUse a **buffered reader** so the file is not loaded at once:\n\n```kotlin\nFile("notes.txt").useLines { lines ->\n    lines.forEach { println(it) }\n}\n```\n\n| approach | memory | speed |\n|---|---|---|\n| `readLines()` | whole file | fast |\n| `useLines {}` | one line | fast |\n\nThe cost is linear: $O(n)$ in the number of lines, e.g. $$T(n) = c \\cdot n$$\n\n> Tip: close the file, `useLines` does it for you.\n\n1. open\n2. read\n3. close',
    },
    [u2]: { id: u2, parentId: a1, childrenIds: [a2], role: 'user', content: 'Thanks! And a very long word: Pneumonoultramicroscopicsilicovolcanoconiosis-and-a-URL-https://example.com/a/very/long/path/that/should/wrap/somewhere/nice', timestamp: t0 + 4, models: ['mock'] },
    [a2]: { id: a2, parentId: u2, childrenIds: [], role: 'assistant', model: 'mock', done: true, timestamp: t0 + 6, content: 'It wraps. Here is a wide line of code that scrolls in its own box:\n\n```\n' + 'x'.repeat(300) + '\n```' },
  };
  return { currentId: a2, messages };
}

try {
  await s.step('seed: user, pending user, chats, share, archived chat, note, knowledge, model, prompt, skill, group', async () => {
    const user = await api(BASE, token, 'POST', '/api/v1/auths/add', { name: USER.name, email: USER.email, password: USER.password, role: 'user' });
    ids.user = user.id;
    await api(BASE, token, 'POST', '/api/v1/auths/add', { name: PENDING.name, email: PENDING.email, password: PENDING.password, role: 'pending' });
    const chat = await api(BASE, token, 'POST', '/api/v1/chats/new', { chat: { title: 'Reading files in Kotlin', models: ['mock'], history: richHistory(), messages: [], tags: [], files: [], timestamp: Date.now() } });
    ids.chat = chat.id;
    await api(BASE, token, 'POST', `/api/v1/chats/${chat.id}/tags`, { name: 'kotlin' }).catch(() => {});
    const shared = await api(BASE, token, 'POST', `/api/v1/chats/${chat.id}/share`);
    ids.share = shared.share_id;
    await api(BASE, token, 'POST', `/api/v1/chats/shared/${chat.id}/access/update`, { access_grants: [{ principal_type: 'anyone', principal_id: '*', permission: 'read' }] });
    const old = await api(BASE, token, 'POST', '/api/v1/chats/new', { chat: { title: 'An old chat', models: ['mock'], history: richHistory(), messages: [], tags: [], files: [], timestamp: Date.now() } });
    await api(BASE, token, 'POST', `/api/v1/chats/${old.id}/archive`);
    for (let i = 1; i <= 8; i++) {
      await api(BASE, token, 'POST', '/api/v1/chats/new', { chat: { title: `Chat number ${i} with a title long enough to be cut off in the sidebar`, models: ['mock'], history: richHistory(), messages: [], tags: [], files: [], timestamp: Date.now() } });
    }
    const folder = await api(BASE, token, 'POST', '/api/v1/folders/', { name: 'Research' });
    const inFolder = await api(BASE, token, 'POST', '/api/v1/chats/new', { chat: { title: 'Filed away', models: ['mock'], history: richHistory(), messages: [], tags: [], files: [], timestamp: Date.now() } });
    await api(BASE, token, 'POST', `/api/v1/chats/${inFolder.id}/folder`, { folder_id: folder.id });
    const pinned = await api(BASE, token, 'POST', '/api/v1/chats/new', { chat: { title: 'Pinned plan', models: ['mock'], history: richHistory(), messages: [], tags: [], files: [], timestamp: Date.now() } });
    await api(BASE, token, 'POST', `/api/v1/chats/${pinned.id}/pin`);
    const note = await api(BASE, token, 'POST', '/api/v1/notes/create', {
      title: 'Trip plan',
      data: { content: { md: '# Trip plan\n\n- book the train\n- pack a **raincoat**\n\n```\nleave at 07:30\n```', html: '', json: null } },
    });
    ids.note = note.id;
    const kb = await api(BASE, token, 'POST', '/api/v1/knowledge/create', { name: 'Field guide', description: 'Notes from the trip', access_grants: [] });
    ids.kb = kb.id;
    const file = await upload(token, 'birds.txt', 'The heron nests by the lake in spring. The kestrel hunts over the fields.');
    await waitFor(async () => (await api(BASE, token, 'GET', `/api/v1/files/${file.id}/process/status`).catch(() => ({}))).status !== 'pending', { timeout: 30000, what: 'file processed' }).catch(() => {});
    await api(BASE, token, 'POST', `/api/v1/knowledge/${kb.id}/file/add`, { file_id: file.id });
    await api(BASE, token, 'POST', '/api/v1/models/create', {
      id: 'trip-helper',
      base_model_id: 'mock',
      name: 'Trip helper',
      meta: { description: 'Answers questions about the trip', profile_image_url: '', capabilities: { vision: false }, knowledge: [{ id: kb.id, name: kb.name, type: 'collection' }], tags: [{ name: 'travel' }] },
      params: { system: 'You help plan trips.' },
      access_grants: [],
      is_active: true,
    });
    const prompt = await api(BASE, token, 'POST', '/api/v1/prompts/create', { command: 'summary', name: 'Summary', content: 'Summarise this in three bullet points:\n\n{{CLIPBOARD}}', access_grants: [] });
    ids.prompt = prompt.id;
    const skill = await api(BASE, token, 'POST', '/api/v1/skills/create', { id: 'tidy-writer', name: 'Tidy writer', description: 'Writes short, plain sentences', content: 'Write short sentences. Avoid jargon.', access_grants: [], is_active: true }).catch(() => null);
    ids.skill = skill?.id;
    await api(BASE, token, 'POST', '/api/v1/groups/create', { name: 'Writers', description: 'People who write the docs' });
    await api(BASE, token, 'POST', '/api/v1/configs/suggestions', {
      suggestions: [
        { title: ['Plan a trip', 'to the coast for a weekend'], content: 'Plan a weekend trip to the coast with train times.' },
        { title: ['Explain a concept', 'like I am new to it'], content: 'Explain how a hash map works, simply.' },
      ],
    });
  });

  // ---- signed out ------------------------------------------------------------------------------------------------
  await screen('auth', '/auth', { ready: '#email' });
  await screen('shared-chat', `/s/${ids.share}`, { ready: '[data-testid="message-render"]' });
  await s.step('pending account', async () => {
    await signIn(s, PENDING).catch(() => {}); // the pending screen replaces the shell: signIn's sidebar wait fails
  });
  await screen('pending', '/', { ready: '[data-testid="pending-screen"]' });
  await s.step('sign out the pending account', async () => {
    await s.navigating(async () => {
      await page.evaluate(() => localStorage.clear());
      await page.goto(`${s.BASE}/auth`, { waitUntil: 'domcontentloaded' });
    });
    await page.waitForSelector('#email', { visible: true });
  });

  // ---- signed in (admin) -----------------------------------------------------------------------------------------
  await s.step('sign in', () => signIn(s, ADMIN));
  await screen('chat-new', '/', { ready: '[data-testid="composer-input"]' });
  await screen('chat-thread', `/c/${ids.chat}`, { ready: '[data-testid="message-render"]' });
  await screen('chat-temporary', '/?temporary=1', { ready: '[data-testid="composer-input"]' });
  await screen('drawer', '/', {
    sideways: false,
    open: async () => {
      await s.goto('/', { waitFor: '[data-testid="composer-input"]' });
      const vw = await page.evaluate(() => window.innerWidth);
      if (vw <= 760) {
        await page.click('[data-testid="drawer-open"]');
        await page.waitForSelector('[data-testid="sidebar"]', { visible: true });
        await sleep(400);
      }
    },
  });
  await screen('archived', '/archived', { ready: '[data-testid="archived-page"]' });
  await screen('notes', '/notes');
  await screen('note-editor', `/notes/${ids.note}`, { ready: '.cm-content' });
  await screen('images', '/images');
  await screen('workspace', '/workspace');
  await screen('models', '/workspace/models');
  await screen('model-new', '/workspace/models/new');
  await screen('model-editor', '/workspace/models/edit/trip-helper');
  await screen('knowledge', '/workspace/knowledge', { ready: '[data-testid="knowledge-list-page"]' });
  await screen('knowledge-base', `/workspace/knowledge/${ids.kb}`, { ready: '[data-testid="knowledge-name"]' });
  await screen('prompts', '/workspace/prompts');
  await screen('prompt-new', '/workspace/prompts/new');
  await screen('prompt-editor', `/workspace/prompts/${ids.prompt}`);
  await screen('skills', '/workspace/skills');
  await screen('skill-new', '/workspace/skills/new');
  if (ids.skill) await screen('skill-editor', `/workspace/skills/${ids.skill}`);
  await screen('tools', '/workspace/tools');
  for (const tab of ['account', 'general', 'prompt', 'personalization', 'voice', 'chats', 'shared', 'about']) {
    // A dialog over the page on desktop, the settings page itself on phones.
    // Phones redirect to the settings page (`/settings/<tab>`, the tab named by the URL) instead of the dialog.
    await screen(`settings-${tab}`, `/#settings/${tab}`, {
      ready: `[data-testid="settings-panel-${tab}"], [data-testid="frame-tab-${tab}"]`,
      h1: false,
    });
  }
  for (const tab of ['users', 'groups', 'connections', 'models']) await screen(`admin-${tab}`, `/admin/${tab}`);
  for (const section of ['general', 'auth', 'documents', 'web', 'audio', 'images', 'code', 'interface', 'database']) {
    await screen(`admin-settings-${section}`, section === 'general' ? '/admin/settings' : `/admin/settings?section=${section}`);
  }
  await screen('licences', '/licences');
  await screen('dev-kit', '/dev/kit', { spinners: false }); // the kit shows its spinners and skeletons on purpose
  await screen('not-found', '/no/such/page');

  // ---- signed in (regular user) ----------------------------------------------------------------------------------
  await s.step('sign in as a regular user', async () => {
    await signOut(s);
    await signIn(s, USER);
  });
  await screen('user-chat-new', '/', { ready: '[data-testid="composer-input"]' });
  await screen('user-workspace', '/workspace');
  // Without workspace permissions (a fresh server's defaults): what a regular user sees on each workspace page.
  for (const page of ['models', 'knowledge', 'prompts', 'tools', 'skills']) await screen(`user-${page}`, `/workspace/${page}`);
  await screen('user-forbidden', '/admin/users');

  await finish(s);
} catch (err) {
  await finish(s, err);
}
