// Journey 1, a new team: Atrium on an empty server, set up through the UI only.
//
//  1. The first visitor sets Atrium up and becomes its admin.
//  2. The admin connects the team's model server (an OpenAI-compatible connection to `owc mock-llm`) and lets
//     everyone use one model.
//  3. People join: the admin adds Ann's account; sign-ups are opened with approval, Bob signs up in his own browser,
//     waits, and is let in by the admin while his page is open (it moves on by itself).
//  4. A group "Research" with both of them gets a permission the defaults don't give (knowledge bases).
//  5. Ann signs in: she sees the shared model, chats with it, and has the Knowledge workspace through her group;
//     Bob, approved, does the same in his browser.
// Screens along the way: 1440 and 390 shots, axe, no sideways scrolling.
//
// The e2e backend is replaced by a bare server on the same port (no admin, no connection); the mock LLM runs on
// <port>+1 as usual.
import { api, apiToken, axe, finish, launch, noSidewaysScroll, shots, waitFor } from '../lib.mjs';
import { bareServer } from '../auth-screens/lib/util.mjs';
import { SHOTS, expectText, expectToast, person, press, signInOn, startMockLlm, type, visibleModels } from './lib/journey.js';

const base = process.argv[2];
const PORT = Number(new URL(base).port);
const bare = await bareServer(base);
const mock = await startMockLlm(PORT + 1);
const s = await launch(base, { tag: 'journey:team', out: SHOTS });
const { page } = s;
const P = 'admin-connections-models';

const ADMIN = { name: 'Rosa Admin', email: 'rosa@team.test', password: 'rosa-admin-pw' };
const ANN = { name: 'Ann Archer', email: 'ann@team.test', password: 'ann-start-pw' };
const BOB = { name: 'Bob Baker', email: 'bob@team.test', password: 'bob-signup-pw' };
const asAdmin = async (method, p, body) => api(s.BASE, await apiToken(s.BASE, ADMIN), method, p, body);
const userRow = (email) => `[data-testid="aug-user-row"][data-email="${email}"]`;

try {
  await s.step('the first visitor sets Atrium up and is its admin', async () => {
    await s.goto('/', { waitFor: '[data-testid="auth-setup-form"]' });
    await expectText(page, /Set up Atrium/);
    await shots(s, SHOTS, 'team-setup', { prepare: () => page.waitForSelector('[data-testid="auth-setup-form"]', { visible: true }) });
    await axe(s, 'setup');
    await type(page, 'name', ADMIN.name);
    await type(page, 'email', ADMIN.email);
    await type(page, 'password', ADMIN.password);
    await type(page, 'confirm-password', ADMIN.password);
    await s.navigating(async () => {
      await page.click('[data-testid="auth-submit"]');
      await page.waitForSelector('[data-testid="sidebar"]', { visible: true, timeout: 20000 });
    });
    const me = await page.evaluate(async () => (await (await fetch('/api/v1/me')).json()).role);
    if (me !== 'admin') throw new Error(`role ${me}`);
    await s.idle();
  });

  await s.step('the admin connects the team\'s model server', async () => {
    await s.goto('/admin/connections', { waitFor: `[data-testid="${P}-add-connection"]` });
    await press(page, `[data-testid="${P}-add-connection"]`);
    await page.waitForSelector(`[data-testid="${P}-conn-dialog"]`, { visible: true });
    await page.select(`#${P}-conn-kind`, 'openai');
    await type(page, `${P}-conn-name`, 'Team models');
    await type(page, `${P}-conn-url`, `http://127.0.0.1:${PORT + 1}/v1`);
    await page.select(`#${P}-conn-locality`, 'local');
    await page.select(`#${P}-conn-auth`, 'none');
    await press(page, `[data-testid="${P}-conn-check"]`);
    await waitFor(async () => /Connected/.test(await page.$eval(`[data-testid="${P}-check-result"]`, (e) => e.innerText).catch(() => '')), { what: 'the check' });
    await press(page, `[data-testid="${P}-conn-save"]`);
    const row = `[data-testid="${P}-conn-row"][data-name="Team models"]`;
    await waitFor(async () => (await page.$eval(`${row} [data-testid="${P}-conn-status"]`, (e) => e.innerText.trim()).catch(() => '')) === '3 models', {
      what: 'the connection lists 3 models',
      timeout: 20000,
    });
    await shots(s, SHOTS, 'team-connections');
    await axe(s, 'connections');
    await noSidewaysScroll(s, 'connections');
  });

  await s.step('everyone may use the "mock" model', async () => {
    await s.goto('/admin/models', { waitFor: `[data-testid="${P}-model-row"][data-model-id="mock"]` });
    await press(page, `[data-testid="${P}-model-row"][data-model-id="mock"] [data-testid="${P}-model-edit"]`);
    await page.waitForSelector(`[data-testid="${P}-model-dialog"]`, { visible: true });
    const flip = async (scope, name, on) => {
      await waitFor(
        () =>
          page.evaluate(
            (sc, n, want) => {
              const b = [...document.querySelectorAll(`${sc} button[role="switch"]`)].find((x) => (x.getAttribute('aria-label') || x.textContent).trim() === n);
              if (!b) return false;
              if ((b.getAttribute('aria-checked') === 'true') !== want && b.getAttribute('aria-disabled') !== 'true') b.click();
              return (b.getAttribute('aria-checked') === 'true') === want;
            },
            scope,
            name,
            on,
          ),
        { what: `${name} ${on}` },
      );
    };
    await flip(`[data-testid="${P}-model-access-inherit"]`, 'Use the default access', false);
    await flip(`[data-testid="${P}-model-access-everyone"]`, 'Everyone signed in', true);
    await press(page, `[data-testid="${P}-model-save"]`);
    await waitFor(async () => !(await page.$(`[data-testid="${P}-model-dialog"]`)), { what: 'saved' });
    await waitFor(async () => /Everyone/.test(await page.$eval(`[data-testid="${P}-model-row"][data-model-id="mock"]`, (e) => e.innerText)), { what: 'Everyone' });
    await shots(s, SHOTS, 'team-models');
    await axe(s, 'models');
  });

  await s.step('the admin adds Ann\'s account', async () => {
    await s.goto('/admin/users', { waitFor: '[data-testid="aug-add-user"]' });
    await press(page, '[data-testid="aug-add-user"]');
    await page.waitForSelector('[data-testid="aug-add-dialog"]', { visible: true });
    await type(page, 'aug-add-name', ANN.name);
    await type(page, 'aug-add-email', ANN.email);
    await type(page, 'aug-add-password', ANN.password);
    await press(page, '[data-testid="aug-add-submit"]');
    await expectToast(page, /Ann Archer/);
    await page.waitForSelector(userRow(ANN.email));
  });

  await s.step('sign-ups open, with approval by an admin', async () => {
    await s.goto('/admin/settings?section=auth', { waitFor: '[data-testid="as-panel-auth"]' });
    await waitFor(() => page.$eval('[data-testid="as-panel-auth"]', (p) => !p.querySelector('[aria-busy="true"], .ui-skeleton')).catch(() => false), { what: 'sign-in settings' });
    await page.evaluate(() => {
      const b = [...document.querySelectorAll('[data-testid="as-auth-accounts"] button[role="switch"]')].find((x) => (x.getAttribute('aria-label') || x.textContent).trim() === 'Allow sign-ups');
      if (b.getAttribute('aria-checked') !== 'true') b.click();
    });
    await page.select('#as-auth-defaultrole', 'pending');
    await waitFor(() => page.$eval('[data-testid="as-auth-save"]', (b) => !b.disabled), { what: 'changes to save' });
    await press(page, '[data-testid="as-auth-save"]');
    await expectToast(page, /saved/i);
    const methods = await (await fetch(`${s.BASE}/api/v1/auth/methods`)).json();
    if (!methods.signupEnabled) throw new Error('sign-up is not offered');
  });

  const bob = await person(s, 'Bob');
  await s.step('Bob signs up in his own browser and waits for approval', async () => {
    await bob.page.goto(`${s.BASE}/auth?mode=signup`, { waitUntil: 'domcontentloaded' });
    await bob.page.waitForSelector('[data-testid="auth-signup-form"]', { visible: true });
    await type(bob.page, 'name', BOB.name);
    await type(bob.page, 'email', BOB.email);
    await type(bob.page, 'password', BOB.password);
    if (await bob.page.$('#confirm-password')) await type(bob.page, 'confirm-password', BOB.password);
    await press(bob.page, '[data-testid="auth-submit"]');
    await bob.page.waitForSelector('[data-testid="pending-screen"]', { visible: true, timeout: 20000 });
    await expectText(bob.page, /rosa@team\.test/);
  });

  await s.step('the admin sees him waiting, live, and lets him in; his page moves on by itself', async () => {
    await s.goto('/admin/users', { waitFor: '[data-testid="aug-add-user"]' });
    await page.waitForSelector('[data-testid="aug-pending-notice"]', { visible: true });
    await expectText(page, /1 person is waiting/);
    await press(page, '[data-testid="aug-show-pending"]');
    await page.waitForSelector(userRow(BOB.email));
    await press(page, `${userRow(BOB.email)} [data-testid="aug-user-menu"]`);
    await press(page, '[data-testid="aug-action-approve"]');
    await expectToast(page, /can sign in now/);
    await bob.page.waitForSelector('[data-testid="sidebar"]', { visible: true, timeout: 30000 });
  });

  let research;
  await s.step('a group "Research" with Ann and Bob may build knowledge bases', async () => {
    await s.goto('/admin/groups', { waitFor: '[data-testid="aug-groups"]' });
    await press(page, '[data-testid="aug-new-group"]');
    await page.waitForSelector('[data-testid="aug-new-group-dialog"]', { visible: true });
    await type(page, 'aug-group-name', 'Research');
    await type(page, 'aug-group-description', 'Reads papers, builds the knowledge bases');
    for (const u of [ANN, BOB]) {
      await type(page, 'aug-group-members-search', u.name.split(' ')[0]);
      await press(page, `[data-testid="aug-pick"][data-email="${u.email}"]`);
    }
    await waitFor(() => page.$eval('[data-testid="aug-picked"]', (p) => /Ann Archer/.test(p.innerText) && /Bob Baker/.test(p.innerText)), { what: 'two picked' });
    await press(page, '[data-testid="aug-new-group-perms-toggle"]');
    const perm = '[data-testid="aug-new-group-dialog"] [data-perm="workspace.knowledge"] button[role="switch"]';
    await page.waitForSelector(perm);
    await page.$eval(perm, (b) => b.click());
    await waitFor(() => page.$eval(perm, (b) => b.getAttribute('aria-checked') === 'true'), { what: 'knowledge on' });
    await press(page, '[data-testid="aug-new-group-submit"]');
    await expectToast(page, /Created Research/);
    research = (await asAdmin('GET', '/api/v1/groups?limit=50')).items.find((g) => g.name === 'Research');
    if (research?.memberCount !== 2 || research.permissions['workspace.knowledge'] !== true) throw new Error(`group: ${JSON.stringify(research)}`);
    await page.waitForSelector('[data-testid="aug-member-list"]');
    await shots(s, SHOTS, 'team-group');
    await axe(s, 'group');
    await noSidewaysScroll(s, 'group');
  });

  const ann = await person(s, 'Ann');
  await s.step('Ann signs in: the shared model answers her, the group gives her knowledge bases', async () => {
    await signInOn(s, ann.page, ANN);
    const seedLike = { call: async (m, p, b, u) => api(s.BASE, await apiToken(s.BASE, u), m, p, b) };
    const ids = await visibleModels(seedLike, ANN);
    if (JSON.stringify(ids) !== JSON.stringify(['mock'])) throw new Error(`Ann may use ${ids}`);
    await ann.page.waitForSelector('#composer-input', { visible: true });
    await ann.page.type('#composer-input', 'Hello from the research team');
    await ann.page.keyboard.press('Enter');
    await ann.page.waitForSelector('[data-testid="message-assistant"]', { visible: true, timeout: 20000 });
    await waitFor(
      () => ann.page.$eval('[data-testid="message-assistant"]', (e) => e.dataset.status === 'completed' || /\w{3,}/.test(e.innerText)).catch(() => false),
      { what: 'a reply', timeout: 30000 },
    );
    // The permission comes from the group (the defaults leave knowledge bases out).
    await waitFor(
      async () => {
        await ann.page.goto(`${s.BASE}/workspace/knowledge`, { waitUntil: 'domcontentloaded' });
        await ann.page.waitForSelector('[data-testid="knowledge-list-page"]', { visible: true });
        await ann.page.waitForSelector('[data-testid="knowledge-new"], [data-testid="knowledge-empty-new"], [data-testid="knowledge-no-create"]', { visible: true });
        return !(await ann.page.$('[data-testid="knowledge-no-create"]'));
      },
      { what: 'knowledge bases allowed', timeout: 70000, interval: 3000 },
    );
  });

  await s.step('Bob, approved, uses Atrium too', async () => {
    await bob.page.goto(`${s.BASE}/`, { waitUntil: 'domcontentloaded' });
    await bob.page.waitForSelector('#composer-input', { visible: true });
    await bob.page.type('#composer-input', 'First question');
    await bob.page.keyboard.press('Enter');
    await bob.page.waitForSelector('[data-testid="message-assistant"]', { visible: true, timeout: 20000 });
    const users = (await asAdmin('GET', `/api/v1/users?q=${encodeURIComponent(BOB.email)}`)).items;
    if (users[0]?.role !== 'user') throw new Error(`Bob is ${users[0]?.role}`);
  });

  await ann.ctx.close();
  await bob.ctx.close();
  await finish(s);
} catch (err) {
  await finish(s, err);
} finally {
  await bare.stop();
  await mock.stop();
}
