// Memories (Settings › Personalisation): the switch, add, edit, search, delete, clear all, server errors, memories a
// model saves showing up without a reload, and the `memory` feature flag on the messages the chat sends.
import { launch, signIn, shots, axe, noSidewaysScroll, apiToken, api, finish, waitFor, sleep } from '../lib.mjs';
import { SHOTS, sel, expectText, expectToast, openTab, press, fill, toggleState, uiSettings, load } from './helpers.js';

const base = process.argv[2];
const s = await launch(base, { tag: 'memories-voice:memories', out: SHOTS });
const { page } = s;
const USE = 'Use memories in chats';
const memoryRows = () => page.$$eval('[data-testid="memory"]', (els) => els.map((e) => e.querySelector('.memories-voice-item-text').innerText));

let err;
let token;
try {
  token = await apiToken(base);
  // Suites share one database: start from no memories and the switch off.
  await api(base, token, 'DELETE', '/api/v1/memories/delete/user');
  await api(base, token, 'POST', '/api/v1/users/user/settings/update', { ui: { ...(await uiSettings(base, token)), memory: false } });

  await s.step('sign in', () => signIn(s));

  await s.step('empty: the tab explains memories and offers to add one', async () => {
    await openTab(s, 'personalization', '[data-testid="memories"]');
    await expectText(s, /No memories yet/);
    const sw = await toggleState(s, USE);
    if (sw.on || sw.disabled) throw new Error(`switch should be off and enabled: ${JSON.stringify(sw)}`);
    await shots(s, SHOTS, 'memories-empty', {
      prepare: async () => {
        await page.waitForSelector('[data-testid="memories"]', { visible: true });
        await sleep(250);
      },
    });
    await openTab(s, 'personalization', '[data-testid="memories"]');
    await axe(s, 'memories-empty');
  });

  await s.step('turn on "Use memories in chats" (stored in the user settings)', async () => {
    await page.click(`button[role="switch"][aria-label="${USE}"]`);
    await waitFor(async () => (await uiSettings(base, token)).memory === true, { what: 'ui.memory saved' });
    await expectToast(s, /Saved/);
  });

  await s.step('add memories from the dialog (keyboard only)', async () => {
    await press(s, '[data-testid="memories-add"]');
    await page.waitForSelector('[data-testid="memory-editor"]', { visible: true });
    // Saving nothing is caught before sending.
    await press(s, '[data-testid="memory-editor-save"]');
    await expectText(s, /Write what should be remembered\./);
    await page.type('#memory-content', 'I keep a vegetable garden and water it on Fridays.');
    await page.select('[data-testid="memory-editor"] select', 'user');
    await page.type('#memory-path', '/home//garden/');
    await sleep(200);
    await shots(s, SHOTS, 'memory-editor', {
      prepare: async () => {
        await page.waitForSelector('[data-testid="memories"]', { visible: true });
        await sleep(200);
        if (!(await page.$('[data-testid="memory-editor"]'))) {
          await page.click('[data-testid="memories-add"]');
          await page.waitForSelector('#memory-content', { visible: true });
          await page.type('#memory-content', 'I keep a vegetable garden and water it on Fridays.');
          await page.select('[data-testid="memory-editor"] select', 'user');
          await page.type('#memory-path', '/home//garden/');
          await sleep(250);
        }
      },
    });
    await openTab(s, 'personalization', '[data-testid="memories"]');
    await press(s, '[data-testid="memories-add"]');
    await page.waitForSelector('#memory-content', { visible: true });
    await sleep(250);
    await axe(s, 'memory-editor');
    await page.type('#memory-content', 'I keep a vegetable garden and water it on Fridays.');
    await page.select('[data-testid="memory-editor"] select', 'user');
    await page.type('#memory-path', '/home//garden/');
    await page.keyboard.down('Control');
    await page.keyboard.press('Enter');
    await page.keyboard.up('Control');
    await page.waitForSelector('[data-testid="memory-editor"]', { hidden: true });
    await expectToast(s, /Memory saved/);

    await press(s, '[data-testid="memories-add"]');
    await page.waitForSelector('#memory-content', { visible: true });
    await page.type('#memory-content', 'Prefers short answers with code examples in Kotlin.');
    await press(s, '[data-testid="memory-editor-save"]');
    await page.waitForSelector('[data-testid="memory-editor"]', { hidden: true });
    await waitFor(async () => (await memoryRows()).length === 2, { what: 'two memories listed' });

    const stored = await api(base, token, 'GET', '/api/v1/memories/');
    const garden = stored.find((m) => m.content.includes('garden'));
    if (!garden || garden.type !== 'user' || garden.path !== 'home/garden') throw new Error(`stored: ${JSON.stringify(stored)}`);
    if (stored.find((m) => m.content.includes('Kotlin'))?.type !== 'context') throw new Error('default kind is Context');
    // Newest first.
    const rows = await memoryRows();
    if (!rows[0].includes('Kotlin')) throw new Error(`order: ${rows}`);
    await expectText(s, /About you/);
    await expectText(s, /home\/garden/);
  });

  await s.step('a server error is shown in the dialog', async () => {
    s.expectHttp(400, /^\/api\/v1\/memories\/add$/, 'POST');
    await press(s, '[data-testid="memories-add"]');
    await page.waitForSelector('#memory-content', { visible: true });
    await page.type('#memory-content', 'Something');
    await page.type('#memory-path', 'a/../b');
    await press(s, '[data-testid="memory-editor-save"]');
    await expectText(s, /Invalid memory path/);
    await press(s, '[data-testid="memory-editor-cancel"]');
    await page.waitForSelector('[data-testid="memory-editor"]', { hidden: true });
    if ((await memoryRows()).length !== 2) throw new Error('nothing new should be listed');
  });

  await s.step('search filters as you type', async () => {
    await page.type('#memories-search', 'garden fridays');
    await waitFor(async () => (await memoryRows()).length === 1, { what: 'one match' });
    await expectText(s, /1 of 2 match/);
    await fill(s, '#memories-search', 'sailing');
    await expectText(s, /No memories match “sailing”\./);
    await fill(s, '#memories-search', 'HOME/GARDEN');
    await waitFor(async () => (await memoryRows()).length === 1, { what: 'path matches' });
    await fill(s, '#memories-search', '');
    await waitFor(async () => (await memoryRows()).length === 2, { what: 'all again' });
  });

  await s.step('edit a memory', async () => {
    const idx = (await memoryRows()).findIndex((t) => t.includes('Kotlin'));
    const edits = await page.$$('[data-testid="memory-edit"]');
    await edits[idx].click();
    await page.waitForSelector('#memory-content', { visible: true });
    const before = await page.$eval('#memory-content', (e) => e.value);
    if (!before.includes('Kotlin')) throw new Error(`editor shows ${before}`);
    await fill(s, '#memory-content', 'Prefers short answers with code examples in Kotlin or Rust.');
    await fill(s, '#memory-path', 'work');
    await press(s, '[data-testid="memory-editor-save"]');
    await expectToast(s, /Memory updated/);
    await waitFor(async () => (await memoryRows()).some((t) => t.includes('or Rust')), { what: 'edited text listed' });
    const stored = await api(base, token, 'GET', '/api/v1/memories/');
    const m = stored.find((x) => x.content.includes('Rust'));
    if (!m || m.path !== 'work' || stored.length !== 2) throw new Error(`stored: ${JSON.stringify(stored)}`);
    await shots(s, SHOTS, 'memories-list', {
      prepare: async () => {
        await page.waitForSelector('[data-testid="memories-list"]', { visible: true });
        await sleep(250);
      },
    });
    await openTab(s, 'personalization', '[data-testid="memories-list"]');
    await axe(s, 'memories-list');
    await noSidewaysScroll(s, 'memories-list');
  });

  await s.step('a memory saved elsewhere shows up when the window comes back', async () => {
    await api(base, token, 'POST', '/api/v1/memories/add', { content: 'Has a cat called Miso.', type: 'user' });
    await page.evaluate(() => window.dispatchEvent(new Event('focus')));
    await waitFor(async () => (await memoryRows()).some((t) => t.includes('Miso')), { what: 'new memory listed' });
  });

  await s.step('delete one memory', async () => {
    const idx = (await memoryRows()).findIndex((t) => t.includes('Miso'));
    const buttons = await page.$$('[data-testid="memory-delete"]');
    await buttons[idx].click();
    await expectToast(s, /Memory deleted/);
    await waitFor(async () => !(await memoryRows()).some((t) => t.includes('Miso')), { what: 'row gone' });
    const stored = await api(base, token, 'GET', '/api/v1/memories/');
    if (stored.some((m) => m.content.includes('Miso'))) throw new Error('still stored');
  });

  await s.step('chats send the memory flag while the switch is on', async () => {
    const bodies = [];
    const onRequest = (r) => {
      if (r.method() === 'POST' && new URL(r.url()).pathname === '/api/chat/completions') bodies.push(JSON.parse(r.postData() || '{}'));
    };
    page.on('request', onRequest);
    try {
      await load(s, '/', sel.input);
      await page.type(sel.input, 'What do I water on Fridays?');
      await page.keyboard.press('Enter');
      await waitFor(() => bodies.length === 1, { what: 'completion request' });
      if (bodies[0].features?.memory !== true) throw new Error(`features: ${JSON.stringify(bodies[0].features)}`);
      await waitFor(() => page.$$eval(sel.ai, (els) => els.length === 1 && els[0].dataset.streaming === 'false'), { timeout: 30000, what: 'reply done' });

      // Off: the next chat doesn't ask for memories.
      await api(base, token, 'POST', '/api/v1/users/user/settings/update', { ui: { ...(await uiSettings(base, token)), memory: false } });
      await load(s, '/', sel.input);
      await page.type(sel.input, 'And now without memories.');
      await page.keyboard.press('Enter');
      await waitFor(() => bodies.length === 2, { what: 'second completion request' });
      if (bodies[1].features?.memory === true) throw new Error(`features: ${JSON.stringify(bodies[1].features)}`);
      await waitFor(() => page.$$eval(sel.ai, (els) => els.length === 1 && els[0].dataset.streaming === 'false'), { timeout: 30000, what: 'reply done' });
    } finally {
      page.off('request', onRequest);
    }
  });

  await s.step('delete all memories after confirming', async () => {
    await openTab(s, 'personalization', '[data-testid="memories-list"]');
    await press(s, '[data-testid="memories-clear"]');
    await page.waitForSelector('[data-testid="confirm-dialog-confirm"]', { visible: true });
    await expectText(s, /Delete all memories\?/);
    await sleep(250);
    await axe(s, 'memories-clear-confirm');
    await press(s, '[data-testid="confirm-dialog-confirm"]');
    await expectToast(s, /All memories deleted/);
    await expectText(s, /No memories yet/);
    const stored = await api(base, token, 'GET', '/api/v1/memories/');
    if (stored.length !== 0) throw new Error(`left: ${stored.length}`);
  });
} catch (e) {
  err = e;
}
await finish(s, err);
