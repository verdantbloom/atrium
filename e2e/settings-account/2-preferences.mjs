// settings-account e2e, part 2: General, System prompt, Chats and About (features/auth.md rule 23, chats export,
// import and bulk actions).
//   - General: default model, "Send with Enter", the notification sound are stored in /me/settings; a change made on
//     another device shows up live (`user.settings_changed`)
//   - System prompt: saved, then cleared (null)
//   - Chats: export downloads the JSON Lines file of every chat; importing it adds the chats again; archive all; delete
//     all with the count
//   - About: the server and API versions from /instance
//
//   node e2e/settings-account/2-preferences.mjs http://127.0.0.1:22450
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { axe, finish, launch, noSidewaysScroll, seeder, signIn, waitFor } from '../lib.mjs';
import { choose, expectText, expectToast, flip, selectValue, shotsKeep, toggleState } from '../auth-screens/lib/util.mjs';
import { confirm, openTab, textFile } from './helpers.js';

const s = await launch(process.argv[2], { tag: 'settings-account/preferences' });
const { page } = s;
const seed = await seeder(s.BASE);
const settings = () => page.evaluate(async () => (await fetch('/api/v1/me/settings')).json());
const stats = () => page.evaluate(async () => (await fetch('/api/v1/chats/stats')).json());

try {
  await seed.shareModels();
  const cleo = await seed.user({ name: 'Cleo Prefs' });
  await seed.chat({ title: 'First chat', message: 'Hello there' }, cleo);
  await seed.chat({ title: 'Second chat', message: 'Tell me a fact' }, cleo);

  await s.step('General: the default model is stored', async () => {
    await signIn(s, cleo);
    await openTab(s, 'general', '[data-testid="settings-default-model"] select:not([disabled])');
    await shotsKeep(s, 'settings-general');
    await axe(s, 'settings-general');
    await noSidewaysScroll(s, 'settings-general');
    await choose(page, 'settings-default-model', 'mock-reasoner');
    await expectToast(page, /Saved/);
    await waitFor(async () => JSON.stringify((await settings()).defaultModelIds) === '["mock-reasoner"]', { what: 'defaultModelIds' });
    await choose(page, 'settings-default-model', '');
    await waitFor(async () => (await settings()).defaultModelIds === null, { what: 'back to the server default' });
  });

  await s.step('General: Send with Enter and the notification sound are stored', async () => {
    if (!(await toggleState(page, 'Send with Enter')).on) throw new Error('Send with Enter is off by default');
    await flip(page, 'Send with Enter');
    await waitFor(async () => (await settings()).sendWithEnter === false, { what: 'sendWithEnter false' });
    await expectText(page, /sends, Enter starts a new line/);
    await flip(page, 'Notification sound');
    await waitFor(async () => (await settings()).notificationSound === true, { what: 'notificationSound true' });
  });

  await s.step('a change on another device shows up live', async () => {
    await seed.call('PATCH', '/api/v1/me/settings', { sendWithEnter: true }, cleo);
    await waitFor(async () => (await toggleState(page, 'Send with Enter')).on, { what: 'toggle follows', timeout: 10000 });
  });

  await s.step('System prompt: saved, then cleared', async () => {
    await openTab(s, 'prompt', '#settings-system-prompt');
    await page.type('#settings-system-prompt', 'Answer briefly. Use metric units.');
    await page.click('[data-testid="settings-prompt-save"]');
    await waitFor(async () => (await settings()).systemPrompt === 'Answer briefly. Use metric units.', { what: 'systemPrompt stored' });
    await shotsKeep(s, 'settings-prompt');
    await page.click('[data-testid="settings-prompt-clear"]');
    await waitFor(async () => (await settings()).systemPrompt === null, { what: 'systemPrompt cleared' });
  });

  const downloads = fs.mkdtempSync(path.join(os.tmpdir(), 'atrium-dl-'));
  let exported;
  await s.step('Chats: export downloads every chat as JSON Lines', async () => {
    const cdp = await page.createCDPSession();
    await cdp.send('Browser.setDownloadBehavior', { behavior: 'allow', downloadPath: downloads });
    await openTab(s, 'chats', '[data-testid="settings-chats-export"]');
    await expectText(page, /Remove all 2 chats/);
    await shotsKeep(s, 'settings-chats');
    await axe(s, 'settings-chats');
    await page.click('[data-testid="settings-chats-export"]');
    await expectToast(page, /Export downloaded/);
    const file = await waitFor(() => fs.readdirSync(downloads).find((f) => f.endsWith('.jsonl')), { what: 'the downloaded file' });
    exported = await waitFor(() => {
      const t = fs.readFileSync(path.join(downloads, file), 'utf8');
      return t.trim().split('\n').length === 2 ? t : null;
    }, { what: 'two records' });
    const titles = exported.trim().split('\n').map((l) => JSON.parse(l).chat?.title ?? JSON.parse(l).title);
    if (!titles.includes('First chat')) throw new Error(`exported: ${titles}`);
  });

  await s.step('Chats: importing the export adds the chats again', async () => {
    const input = await page.$('[data-testid="settings-chats-import-file"]');
    await input.uploadFile(textFile('atrium-chats.jsonl', exported));
    await expectToast(page, /Imported 2 chats/);
    await waitFor(async () => (await stats()).total === 4, { what: '4 chats' });
  });

  await s.step('Chats: archive all, then delete all (with the count)', async () => {
    await openTab(s, 'chats', '[data-testid="settings-chats-archive-all"]');
    await page.click('[data-testid="settings-chats-archive-all"]');
    await confirm(s);
    await expectToast(page, /Archived 4 chats/);
    await waitFor(async () => (await stats()).archived === 4, { what: 'all archived' });
    await expectText(page, /Remove all 4 chats/);
    await page.click('[data-testid="settings-chats-delete-all"]');
    await confirm(s);
    await expectToast(page, /Deleted 4 chats/);
    await waitFor(async () => (await stats()).total === 0, { what: 'all deleted' });
    await waitFor(async () => page.$eval('[data-testid="settings-chats-delete-all"]', (e) => e.disabled), { what: 'nothing left to delete' });
  });

  await s.step('About shows the server and API versions', async () => {
    const inst = await (await fetch(`${s.BASE}/api/v1/instance`)).json();
    await openTab(s, 'about', '[data-testid="settings-about-server"]');
    const server = await page.$eval('[data-testid="settings-about-server"]', (e) => e.textContent);
    const apiV = await page.$eval('[data-testid="settings-about-api"]', (e) => e.textContent);
    if (server !== inst.serverVersion || apiV !== inst.apiVersion) throw new Error(`about: ${server} / ${apiV}`);
    await shotsKeep(s, 'settings-about');
    await axe(s, 'settings-about');
  });

  await s.step('the default model choice survives a reload', async () => {
    await openTab(s, 'general', '[data-testid="settings-default-model"] select:not([disabled])');
    if ((await selectValue(page, 'settings-default-model')) !== '') throw new Error('not the server default');
  });

  await finish(s);
} catch (err) {
  await finish(s, err);
}
