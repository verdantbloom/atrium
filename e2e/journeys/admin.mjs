// Admin journey: an admin sets up the server through the real admin UI, and the people using it see each change.
// Three browsers: the admin, Ula (a regular user the admin adds) and Nora (a newcomer who signs up herself).
//
//  1. Admin signs in, opens Admin → Connections from the admin frame and adds a second OpenAI-compatible connection
//     (the mock LLM again, prefix "lab"): checked in the dialog, saved; the row shows the prefix and its 3 models,
//     the server stores it, it survives a reload, and Admin → Models lists the prefixed models.   shots admin-connections
//  2. Admin adds Ula in Admin → Users (Add user dialog); Ula signs in in her own browser: her model picker does not
//     offer lab.mock (connection models are for admins until shared).
//  3. Admin → Models: lab.mock is shared with everyone (model dialog); the row says "Everyone", the server stores the
//     grant and a reload keeps it. Ula reloads: lab.mock is in her picker; she chats with it and gets a reply.
//                                                                                                     shots admin-models
//  4. Admin → Settings → General: sign-ups on, role for new accounts "pending", saved; a reload keeps both.
//                                                                                            shots admin-settings-signup
//  5. Nora (a third browser) creates an account on /auth and lands on the pending screen.          shots admin-pending
//  6. Admin → Users: the pending notice leads to Nora's row; Approve (the server stores role "user"); a reload shows
//     no one pending. Nora's pending screen notices by itself (it polls) and opens the chat; a reload stays there.
//                                                                                              shots admin-users-pending
//  7. Admin → Groups: the default permissions turn file upload off (Ula's composer loses its attach button after a
//     reload); a group "Uploaders" is created, Ula is added as a member and the group allows file upload; the server
//     stores it and a reload of the group's deep link keeps it. Ula (member) has the attach button again, Nora (not a
//     member) doesn't.                                                                       shots admin-group-permissions
//  8. Admin → Settings → Interface: a banner is added and saved (server checked, kept after a reload); Ula and Nora
//     see it at the top of their chat after a reload.                         shots admin-settings-banner, admin-user-chat
//  9. Same section: a prompt suggestion is added; Ula's new chat shows it under the composer and picking it fills the
//     composer.
// Each key screen also gets axe and the no-sideways-scroll check. Every browser's problems fail the run.
//
//   node e2e/journeys/admin.mjs http://127.0.0.1:21440
import { api, apiToken, axe, launch, noSidewaysScroll, pathOf, shots, signIn, sleep, SIZES_3, waitFor, waitPath } from '../lib.mjs';
import { send, waitWords } from '../chat-thread/lib/thread.mjs';
import { openSection, choose, chosen, setToggle, toggleState, saveForm, activate, scrollTo } from '../admin-settings/helpers.js';
import { finishAll } from './lib/notes.mjs';
import {
  SHOTS, TAG, tid, acm, expectText, expectToast, dialog, gone, fill, press, isOn, setSwitch, settled, reload, modelIdsFor, permissionsOf,
  pickerIds,
} from './lib/admin.mjs';

const base = process.argv[2];
const MOCK_URL = `http://127.0.0.1:${Number(new URL(base).port) + 1}/v1`;
const PREFIX = 'lab';
const LAB_MOCK = `${PREFIX}.mock`;
const ULA = { name: `Ula Lind ${TAG}`, email: `ula-${TAG}@atrium.test`, password: `ula-pass-${TAG}` };
const NORA = { name: `Nora Vale ${TAG}`, email: `nora-${TAG}@atrium.test`, password: `nora-pass-${TAG}` };
const GROUP = `Uploaders ${TAG}`;
const BANNER_TITLE = 'Lab models';
const BANNER_TEXT = `The lab connection is open to everyone ${TAG}.`;
const SUGGESTION_TITLE = 'Try the lab model';
const SUGGESTION_TEXT = `Say hello from the lab ${TAG}.`;

const a = await launch(base, { tag: 'journey:admin', out: SHOTS });
const { page } = a;
let u = null; // Ula
let n = null; // Nora
let adminToken;
let groupId;

const key = (s, name, prepare) => shots(s, SHOTS, `admin-${name}`, { sizes: SIZES_3, prepare });
const check = async (s, name) => {
  await axe(s, `admin-${name}`);
  await noSidewaysScroll(s, `admin-${name}`);
};

/** The second row of the OpenAI-compatible section: the connection we add (the seeded one is the first). */
const LAB_ROW = `${acm('section-openai')} ${acm('conn-row')}:nth-child(2)`;
const modelRow = (id) => `${acm('model-row')}[data-model-id="${id}"]`;
const GENERAL = tid('as-panel-general');
const DEFAULT_UPLOAD = `${tid('aug-defaults-editor')} [data-perm="chat.file_upload"] [role="switch"]`;
const GROUP_UPLOAD = `${tid('aug-group-perms')} [data-perm="chat.file_upload"] [role="switch"]`;

async function openConnections() {
  await a.goto('/admin/connections', { waitFor: acm('connections-page') });
  await settled(a);
}

async function openModels() {
  await a.goto('/admin/models', { waitFor: acm('models-page') });
  await settled(a);
}

/** The chat page of a user's browser after a full load: composer ready. */
async function chatHome(s) {
  await s.goto('/', { waitFor: '#composer-input' });
  await s.idle();
}

const hasAttach = async (s) => !!(await s.page.$(tid('composer-attach')));

/** The add-connection dialog, filled in and checked (the phone screenshot reloads the page, so this runs again). */
async function labDialog() {
  if (await page.$(acm('conn-dialog'))) return;
  await page.waitForSelector(acm('add-openai'), { visible: true });
  await settled(a);
  await page.click(acm('add-openai'));
  await dialog(a, acm('conn-dialog'));
  await page.type('#admin-connections-models-conn-url', MOCK_URL);
  await page.type('#admin-connections-models-conn-key', 'lab-key');
  await page.type('#admin-connections-models-conn-prefix', PREFIX);
  await press(a, acm('conn-check'));
  await waitFor(async () => /Connected\. 3 models\./.test(await page.$eval(acm('conn-dialog'), (e) => e.innerText)), { what: 'check result' });
}

let err;
try {
  adminToken = await apiToken(base);

  // ---- 1. a connection ------------------------------------------------------------------------------------------

  await a.step('admin signs in and opens Admin → Connections', async () => {
    await signIn(a);
    await a.goto('/admin', { waitFor: tid('frame-tab-connections') });
    await a.navigating(() => page.click(tid('frame-tab-connections')));
    await waitPath(a, /^\/admin\/connections$/);
    await page.waitForSelector(acm('connections-page'), { visible: true });
    await settled(a);
    if ((await page.$$(`${acm('section-openai')} ${acm('conn-row')}`)).length !== 1) throw new Error('expected only the seeded connection');
  });

  await a.step('admin adds an OpenAI-compatible connection with a prefix', async () => {
    await labDialog();
    await press(a, acm('conn-save'));
    await gone(a, acm('conn-dialog'));
    await expectToast(a, /Connection added/);
    await waitFor(async () => /prefix lab[\s\S]*3 models/.test(await page.$eval(LAB_ROW, (e) => e.innerText).catch(() => '')), { what: 'new row with prefix and models' });
    const cfg = await api(base, adminToken, 'GET', '/openai/config');
    if (cfg.OPENAI_API_BASE_URLS.length !== 2 || cfg.OPENAI_API_BASE_URLS[1] !== MOCK_URL) throw new Error(`stored urls ${cfg.OPENAI_API_BASE_URLS}`);
    if (cfg.OPENAI_API_KEYS[1] !== 'lab-key' || cfg.OPENAI_API_CONFIGS['1']?.prefix_id !== PREFIX || cfg.OPENAI_API_CONFIGS['1']?.enable !== true) {
      throw new Error(`stored connection ${JSON.stringify(cfg)}`);
    }
  });

  await a.step('the connection survives a reload and its models are listed', async () => {
    await reload(a, acm('connections-page'));
    await settled(a);
    await waitFor(async () => /prefix lab[\s\S]*3 models/.test(await page.$eval(LAB_ROW, (e) => e.innerText).catch(() => '')), { what: 'row after reload' });
    const ready = async () => {
      await page.waitForSelector(LAB_ROW, { visible: true });
      await settled(a);
      await waitFor(async () => /3 models/.test(await page.$eval(LAB_ROW, (e) => e.innerText)), { what: 'models counted' });
    };
    await key(a, 'connections', ready);
    await ready();
    await check(a, 'connections');
    await openModels();
    const ids = await page.$$eval(acm('model-row'), (els) => els.map((e) => e.getAttribute('data-model-id')));
    for (const id of [LAB_MOCK, `${PREFIX}.mock-reasoner`, `${PREFIX}.mock-tools`, 'mock']) if (!ids.includes(id)) throw new Error(`Admin → Models rows: ${ids}`);
    await a.goto('/', { waitFor: '#composer-input' });
    const mine = await pickerIds(a);
    if (!mine.includes(LAB_MOCK)) throw new Error(`admin's picker: ${mine}`);
  });

  // ---- 2. a regular user --------------------------------------------------------------------------------------

  await a.step('admin adds Ula in Admin → Users', async () => {
    await a.goto('/admin/users', { waitFor: tid('aug-users-table') });
    await settled(a);
    await page.click(tid('aug-add-user'));
    await dialog(a, tid('aug-add-dialog'));
    await page.type('#aug-add-name', ULA.name);
    await page.type('#aug-add-email', ULA.email);
    await page.type('#aug-add-password', ULA.password);
    if ((await page.$eval(`${tid('aug-add-dialog')} select`, (e) => e.value)) !== 'user') throw new Error('role should default to user');
    await page.click(tid('aug-add-submit'));
    await gone(a, tid('aug-add-dialog'));
    await expectToast(a, new RegExp(`Added ${ULA.name}`));
    await waitFor(() => page.$(`[data-testid="aug-user-row"][data-email="${ULA.email}"]`), { what: "Ula's row" });
    const found = (await api(base, adminToken, 'GET', `/api/v1/users/search?query=${encodeURIComponent(ULA.email)}`)).users.find((x) => x.email === ULA.email);
    if (found?.role !== 'user' || found.name !== ULA.name) throw new Error(`stored ${JSON.stringify(found)}`);
  });

  await a.step('Ula signs in: lab.mock is not offered to her yet', async () => {
    u = await launch(base, { tag: 'journey:admin:ula', out: SHOTS });
    await u.step('sign in', () => signIn(u, ULA));
    await chatHome(u);
    if ((await modelIdsFor(base, ULA)).includes(LAB_MOCK)) throw new Error('lab.mock already offered to Ula');
    const picker = await u.page.$eval(tid('model-picker'), (e) => e.innerText);
    if (picker.includes(LAB_MOCK)) throw new Error(`Ula's picker shows ${picker}`);
  });

  // ---- 3. enable a model for everyone ---------------------------------------------------------------------------

  await a.step('admin shares lab.mock with everyone in Admin → Models', async () => {
    await openModels();
    if (!/Admins only/.test(await page.$eval(modelRow(LAB_MOCK), (e) => e.innerText))) throw new Error('lab.mock should start admins-only');
    await page.click(`${modelRow(LAB_MOCK)} ${acm('model-edit')}`);
    await dialog(a, acm('model-dialog'));
    await setSwitch(a, `${acm('access-everyone')} button[role="switch"]`, true);
    await press(a, acm('model-save'));
    await gone(a, acm('model-dialog'));
    await waitFor(async () => /Everyone/.test(await page.$eval(modelRow(LAB_MOCK), (e) => e.innerText)), { what: 'row says Everyone' });
    const row = (await api(base, adminToken, 'GET', '/api/v1/models/base')).find((m) => m.id === LAB_MOCK);
    if (!row?.access_grants?.some((g) => g.principal_type === 'user' && g.principal_id === '*' && g.permission === 'read')) throw new Error(`stored ${JSON.stringify(row)}`);
    const ids = await modelIdsFor(base, ULA);
    if (!ids.includes(LAB_MOCK) || ids.includes('mock')) throw new Error(`Ula is offered ${ids}`);
  });

  await a.step('the share survives a reload', async () => {
    await reload(a, acm('models-page'));
    await settled(a);
    await waitFor(async () => /Everyone/.test(await page.$eval(modelRow(LAB_MOCK), (e) => e.innerText)), { what: 'Everyone after reload' });
    const ready = async () => {
      await page.waitForSelector(modelRow(LAB_MOCK), { visible: true });
      await settled(a);
    };
    await key(a, 'models', ready);
    await ready();
    await check(a, 'models');
  });

  await a.step('Ula reloads: lab.mock is in her picker and answers', async () => {
    await reload(u, '#composer-input');
    await u.idle();
    const ids = await pickerIds(u);
    if (!ids.includes(LAB_MOCK) || ids.includes('mock')) throw new Error(`Ula's picker: ${ids}`);
    await waitFor(async () => (await u.page.$eval(tid('model-picker'), (e) => e.innerText)).includes(LAB_MOCK), { what: 'lab.mock selected' });
    await send(u, 'Say hello to the lab');
    await waitPath(u, /^\/c\/[0-9a-f-]{36}$/);
    await waitWords(u, -1, 20, 30000);
  });

  // ---- 4-6. sign-ups with approval ------------------------------------------------------------------------------

  await a.step('admin turns on sign-ups for pending accounts in Admin → Settings', async () => {
    await openSection(a, 'general');
    await setToggle(a, GENERAL, 'Allow sign-ups', true);
    await choose(a, GENERAL, 'Role for new accounts', 'pending');
    await saveForm(a, 'general');
    const cfg = await api(base, adminToken, 'GET', '/api/v1/auths/admin/config');
    if (cfg.ENABLE_SIGNUP !== true || cfg.DEFAULT_USER_ROLE !== 'pending') throw new Error(`stored ${cfg.ENABLE_SIGNUP} ${cfg.DEFAULT_USER_ROLE}`);
  });

  await a.step('the sign-up settings survive a reload', async () => {
    await reload(a, GENERAL);
    await openSection(a, 'general');
    if (!(await toggleState(a, GENERAL, 'Allow sign-ups'))) throw new Error('sign-ups off after reload');
    if ((await chosen(a, GENERAL, 'Role for new accounts')) !== 'pending') throw new Error('role changed after reload');
    const ready = async () => {
      await page.waitForSelector(GENERAL, { visible: true });
      await settled(a);
    };
    await key(a, 'settings-signup', ready);
    await ready();
    await check(a, 'settings-signup');
  });

  await a.step('Nora signs up on /auth and waits for approval', async () => {
    n = await launch(base, { tag: 'journey:admin:nora', out: SHOTS });
    await n.goto('/auth', { waitFor: tid('auth-switch') });
    await n.page.click(tid('auth-switch'));
    await n.page.waitForSelector(`${tid('auth-signup-form')} #name`, { visible: true });
    await n.page.type('#name', NORA.name);
    await n.page.type('#email', NORA.email);
    await n.page.type('#password', NORA.password);
    await n.navigating(async () => {
      await n.page.click(tid('auth-submit'));
      await n.page.waitForSelector(tid('pending-screen'), { visible: true, timeout: 20000 });
    });
    await expectText(n, /Waiting for approval/);
    const ready = async () => {
      await n.page.waitForSelector(tid('pending-screen'), { visible: true, timeout: 20000 });
      await n.idle();
    };
    await key(n, 'pending', ready);
    await ready();
    await check(n, 'pending');
    const found = (await api(base, adminToken, 'GET', `/api/v1/users/search?query=${encodeURIComponent(NORA.email)}`)).users.find((x) => x.email === NORA.email);
    if (found?.role !== 'pending') throw new Error(`stored ${JSON.stringify(found)}`);
  });

  await a.step('admin approves Nora in Admin → Users', async () => {
    const noraRow = `[data-testid="aug-user-row"][data-email="${NORA.email}"]`;
    const pendingList = async () => {
      if (!(await page.$(noraRow))) {
        await a.goto('/admin/users', { waitFor: tid('aug-pending-notice') });
        await settled(a);
        await page.click(tid('aug-show-pending'));
      }
      await page.waitForSelector(`${noraRow} ${tid('aug-approve')}`, { visible: true });
      await a.idle(300);
    };
    await a.goto('/admin/users', { waitFor: tid('aug-users-table') });
    await settled(a);
    await page.waitForSelector(tid('aug-pending-notice'), { visible: true });
    await page.click(tid('aug-show-pending'));
    await pendingList();
    if ((await page.$$(tid('aug-user-row'))).length !== 1) throw new Error('only Nora should be pending');
    await key(a, 'users-pending', pendingList);
    await pendingList();
    await check(a, 'users-pending');
    await pendingList();
    await page.click(`${noraRow} ${tid('aug-approve')}`);
    // the last pending account approved: the list shows everyone again, Nora as a user
    await waitFor(async () => !(await page.$(`${noraRow} ${tid('aug-approve')}`)) && /\bUser\b/.test(await page.$eval(noraRow, (e) => e.innerText).catch(() => '')), { what: 'Nora listed as a user' });
    const found = (await api(base, adminToken, 'GET', `/api/v1/users/search?query=${encodeURIComponent(NORA.email)}`)).users.find((x) => x.email === NORA.email);
    if (found?.role !== 'user') throw new Error(`stored ${JSON.stringify(found)}`);
    await reload(a, tid('aug-users-table'));
    await settled(a);
    if (await page.$(tid('aug-pending-notice'))) throw new Error('still someone pending after a reload');
    if (!/user/i.test(await page.$eval(noraRow, (e) => e.innerText))) throw new Error('Nora is not listed as a user');
  });

  await a.step("Nora's pending screen opens the chat by itself", async () => {
    await n.navigating(() => n.page.waitForSelector(tid('sidebar'), { visible: true, timeout: 35000 }));
    await n.idle();
    if (await n.page.$(tid('pending-screen'))) throw new Error('pending screen still shown');
    await reload(n, tid('sidebar'));
    await n.page.waitForSelector('#composer-input', { visible: true });
    if (pathOf(n) !== '/') throw new Error(`Nora is at ${pathOf(n)}`);
    if (await n.page.$(tid('pending-screen'))) throw new Error('pending screen back after a reload');
  });

  // ---- 7. a group with a permission -----------------------------------------------------------------------------

  await a.step('admin turns file upload off in the default permissions', async () => {
    await a.goto('/admin/groups', { waitFor: tid('aug-defaults-open') });
    await settled(a);
    await page.click(tid('aug-defaults-open'));
    await page.waitForSelector(tid('aug-defaults-editor'), { visible: true });
    await a.idle();
    if (!(await isOn(a, DEFAULT_UPLOAD))) throw new Error('file upload should start allowed');
    await setSwitch(a, DEFAULT_UPLOAD, false);
    await press(a, tid('aug-save'));
    await expectToast(a, /Default permissions saved/);
    if ((await api(base, adminToken, 'GET', '/api/v1/users/default/permissions')).chat.file_upload !== false) throw new Error('default not stored');
    await reload(a, tid('aug-defaults-editor'));
    await a.idle();
    if (await isOn(a, DEFAULT_UPLOAD)) throw new Error('default back on after a reload');
    // Ula's composer loses its attach button
    await chatHome(u);
    if (await hasAttach(u)) throw new Error('Ula can still attach files');
  });

  await a.step('admin creates a group that allows file upload, with Ula in it', async () => {
    await a.goto('/admin/groups', { waitFor: tid('aug-new-group') });
    await settled(a);
    await page.click(tid('aug-new-group'));
    await dialog(a, tid('aug-new-group-dialog'));
    await page.type('#aug-group-name', GROUP);
    await page.type('#aug-group-description', 'People who may attach files');
    await page.click(tid('aug-new-group-submit'));
    await gone(a, tid('aug-new-group-dialog'));
    await expectToast(a, new RegExp(`Created ${GROUP}`));
    await waitFor(() => new URL(page.url()).searchParams.get('tab') === 'members', { what: 'members tab' });
    groupId = new URL(page.url()).searchParams.get('group');
    // add Ula
    const ulaSwitch = `[data-testid="aug-member-row"][data-email="${ULA.email}"] [role="switch"]`;
    await fill(a, '#aug-members-search', ULA.email);
    await page.waitForSelector(ulaSwitch, { visible: true });
    await a.idle(300);
    await setSwitch(a, ulaSwitch, true);
    await expectText(a, /1 person in this group/);
    await waitFor(async () => (await api(base, adminToken, 'GET', '/api/v1/groups/')).find((g) => g.id === groupId)?.member_count === 1, { what: 'server: 1 member' });
    // its permission
    await page.click('#aug-group-tab-permissions');
    await page.waitForSelector(tid('aug-group-perms'), { visible: true });
    if (await isOn(a, GROUP_UPLOAD)) throw new Error('a new group already allows file upload');
    await setSwitch(a, GROUP_UPLOAD, true);
    await press(a, tid('aug-save'));
    await expectToast(a, /Permissions saved/);
    const g = (await api(base, adminToken, 'GET', '/api/v1/groups/')).find((x) => x.id === groupId);
    if (g?.name !== GROUP || g.permissions?.chat?.file_upload !== true) throw new Error(`stored group ${JSON.stringify(g)}`);
    if ((await permissionsOf(base, ULA)).chat.file_upload !== true) throw new Error('Ula (member) may not upload');
    if ((await permissionsOf(base, NORA)).chat.file_upload !== false) throw new Error('Nora (not a member) may upload');
  });

  await a.step("the group's permission survives a reload of its deep link", async () => {
    const ready = async () => {
      await page.waitForSelector(tid('aug-group-title'), { visible: true });
      if (!(await page.$(tid('aug-group-perms')))) await page.click('#aug-group-tab-permissions');
      await page.waitForSelector(tid('aug-group-perms'), { visible: true });
      await a.idle(300);
    };
    await a.goto(`/admin/groups?group=${groupId}`, { waitFor: tid('aug-group-title') });
    await ready();
    if (!(await isOn(a, GROUP_UPLOAD))) throw new Error('file upload off after a reload');
    if ((await page.$eval(tid('aug-group-title'), (e) => e.textContent)) !== GROUP) throw new Error('group title');
    await key(a, 'group-permissions', ready);
    await ready();
    await check(a, 'group-permissions');
  });

  await a.step('Ula (member) can attach files again; Nora (not a member) cannot', async () => {
    await chatHome(u);
    await waitFor(() => hasAttach(u), { what: "Ula's attach button" });
    await chatHome(n);
    if (await hasAttach(n)) throw new Error('Nora has the attach button');
  });

  // ---- 8. a banner ----------------------------------------------------------------------------------------------

  await a.step('admin adds a banner in Admin → Settings → Interface', async () => {
    await openSection(a, 'interface');
    await activate(a, tid('as-banner-add'));
    await page.waitForSelector('#as-banner-0-content', { visible: true });
    await fill(a, '#as-banner-0-title', BANNER_TITLE);
    await fill(a, '#as-banner-0-content', BANNER_TEXT);
    await activate(a, tid('as-banners-save'));
    await expectToast(a, /Banners saved/);
    const list = await api(base, adminToken, 'GET', '/api/v1/configs/banners');
    if (list.length !== 1 || list[0].title !== BANNER_TITLE || list[0].content !== BANNER_TEXT) throw new Error(`stored ${JSON.stringify(list)}`);
  });

  await a.step('the banner survives a reload of the settings', async () => {
    const ready = async () => {
      await page.waitForSelector('#as-banner-0-content', { visible: true });
      await settled(a);
    };
    await reload(a, tid('as-panel-interface'));
    await ready();
    if ((await page.$eval('#as-banner-0-content', (e) => e.value)) !== BANNER_TEXT) throw new Error('banner text after reload');
    await key(a, 'settings-banner', ready);
    await ready();
    await check(a, 'settings-banner');
  });

  await a.step('Ula and Nora see the banner', async () => {
    for (const s of [u, n]) {
      await chatHome(s);
      await s.page.waitForSelector(tid('banners'), { visible: true });
      const text = await s.page.$eval(tid('banners'), (e) => e.innerText);
      if (!text.includes(BANNER_TITLE) || !text.includes(BANNER_TEXT)) throw new Error(`${s.tag} banners: ${text}`);
    }
    const ready = async () => {
      await u.page.waitForSelector(tid('banners'), { visible: true });
      await u.page.waitForSelector(tid('composer-attach'), { visible: true });
      await u.idle(300);
    };
    await ready();
    await key(u, 'user-chat', ready);
    await ready();
    await check(u, 'user-chat');
  });

  // ---- 9. a prompt suggestion ------------------------------------------------------------------------------------

  await a.step('admin adds a prompt suggestion in Admin → Settings → Interface', async () => {
    await openSection(a, 'interface');
    await scrollTo(a, tid('as-suggestions'));
    await activate(a, tid('as-suggestion-add'));
    await page.waitForSelector('#as-suggestion-0-title', { visible: true });
    await fill(a, '#as-suggestion-0-title', SUGGESTION_TITLE);
    await fill(a, '#as-suggestion-0-subtitle', 'for the lab connection');
    await fill(a, '#as-suggestion-0-content', SUGGESTION_TEXT);
    await activate(a, tid('as-suggestions-save'));
    await waitFor(
      async () => {
        const c = await api(base, adminToken, 'GET', '/api/config');
        const sg = (c.default_prompt_suggestions || [])[0];
        return sg && sg.content === SUGGESTION_TEXT && sg.title[0] === SUGGESTION_TITLE;
      },
      { what: 'the suggestion stored' },
    );
  });

  await a.step('Ula sees the suggestion under a new chat; picking it fills the composer', async () => {
    await chatHome(u);
    await u.page.waitForSelector(tid('chat-suggestion'), { visible: true });
    const cards = await u.page.$$eval(tid('chat-suggestion'), (l) => l.map((e) => e.innerText));
    if (cards.length !== 1 || !cards[0].includes(SUGGESTION_TITLE) || !cards[0].includes('for the lab connection')) throw new Error(`cards ${JSON.stringify(cards)}`);
    await u.page.click(tid('chat-suggestion'));
    await waitFor(() => u.page.$eval(tid('composer-input'), (e, want) => e.value === want, SUGGESTION_TEXT), { what: 'the composer holds the suggestion' });
    if ((await u.page.evaluate(() => document.activeElement?.getAttribute('data-testid'))) !== 'composer-input') throw new Error('focus is not in the composer');
    await axe(u, 'admin-user-suggestions');
    await noSidewaysScroll(u, 'admin-user-suggestions');
  });
} catch (e) {
  err = e;
}
await sleep(100);
await finishAll([a, u, n], err);
