// Prompts e2e (1/5), as the admin: Workspace › Prompts on Atrium API v1 (features/prompts.md). Empty state; create
// (command normalised, variables kept verbatim); a duplicate command; edit → versions, tags-only edit adds none;
// restore and delete versions (the live one can't be deleted); someone else's save in between (If-Match, 412);
// list search (2+ characters), filters, tag, sort, paging; on/off; export and import (renamed commands); delete.
//
//   node e2e/prompts-tools/1-prompts.mjs http://127.0.0.1:22442
import { axe, finish, launch, noSidewaysScroll, seeder, shots, signIn, sleep, waitFor, waitPath } from '../lib.mjs';
import {
  SHOTS,
  captureDownloads,
  choose,
  clearToasts,
  clickNamed,
  confirm,
  count,
  expectNoText,
  expectText,
  expectToast,
  fill,
  hasNamed,
  switchState,
  toTop,
  uploadFile,
} from './helpers.js';

const s = await launch(process.argv[2], { tag: 'prompts-tools/prompts', out: new URL('../../build/e2e-fail/prompts-tools', import.meta.url).pathname });
const { page } = s;
const ROW = '[data-testid="prompt-row"]';
const rows = () => page.$$eval(ROW, (els) => els.map((e) => e.dataset.command));
const versions = () => page.$$eval('[data-testid="prompt-version"]', (els) => els.map((e) => e.innerText));
let seed;
let standup;

try {
  seed = await seeder(s.BASE);

  await s.step('empty state for a fresh server', async () => {
    await signIn(s);
    await s.goto('/workspace/prompts', { waitFor: '[data-testid="prompts-page"]' });
    await expectText(s, /No prompts yet/);
    await s.idle();
    await shots(s, SHOTS, 'prompts-tools-prompts-empty');
    await axe(s, 'prompts empty');
  });

  await s.step('PROMPT-1 / PROMPT-4 / PROMPT-8 create a prompt (command without the slash, variables verbatim)', async () => {
    await page.click('[data-testid="prompts-new"]');
    await waitPath(s, /\/workspace\/prompts\/new$/);
    await page.waitForSelector('#prompt-name', { visible: true });
    await page.type('#prompt-name', 'Daily standup');
    // The command follows the name until it is typed.
    await waitFor(async () => (await page.$eval('#prompt-command', (e) => e.value)) === 'daily-standup', { what: 'suggested command' });
    await fill(s, '#prompt-command', '/ Standup');
    await page.type('#prompt-content', 'Hi {{USER_NAME}}, today is {{CURRENT_DATE}}. Yesterday: {{yesterday}}');
    await page.waitForSelector('[data-testid="prompt-variables"]', { visible: true });
    await expectText(s, /\{\{yesterday\}\}\s*you type it/);
    await page.click('[data-testid="prompt-save"]');
    // "/ Standup" keeps its space and is refused before sending.
    await expectText(s, /no spaces/);
    await fill(s, '#prompt-command', '/standup');
    await page.type('#prompt-tags', 'team,');
    await page.type('#prompt-note', 'first draft');
    await page.click('[data-testid="prompt-save"]');
    await waitPath(s, /\/workspace\/prompts\/[0-9a-f-]{36}$/);
    await expectToast(s, /Prompt \/standup created/);
    const id = new URL(page.url()).pathname.split('/').pop();
    standup = await seed.call('GET', `/api/v1/prompts/${id}`);
    if (standup.command !== 'standup' || standup.version !== 1 || standup.myAccess !== 'owner') throw new Error(JSON.stringify(standup));
    if (standup.content !== 'Hi {{USER_NAME}}, today is {{CURRENT_DATE}}. Yesterday: {{yesterday}}') throw new Error(`content ${standup.content}`);
    if (standup.access.everyone !== 'none' || standup.access.grants.length) throw new Error('not private');
    await page.waitForSelector('[data-testid="prompt-version"]');
    const v = await versions();
    if (v.length !== 1 || !/first draft/.test(v[0]) || !/Live/.test(v[0])) throw new Error(`versions ${v}`);
  });

  await s.step('PROMPT-3 a second /STANDUP of the same owner is refused next to the command', async () => {
    s.expectHttp(409, /^\/api\/v1\/prompts$/, 'POST');
    await s.goto('/workspace/prompts/new', { waitFor: '#prompt-name' });
    await page.type('#prompt-name', 'Again');
    await fill(s, '#prompt-command', 'STANDUP');
    await page.type('#prompt-content', 'x');
    await page.click('[data-testid="prompt-save"]');
    await expectText(s, /already have a prompt with the command \/STANDUP/);
    await expectText(s, /Choose another command/);
  });

  await s.step('PROMPT-5 changing the text adds a live version; tags only adds none', async () => {
    await s.goto(`/workspace/prompts/${standup.id}`, { waitFor: '#prompt-content' });
    await fill(s, '#prompt-content', 'Standup v2 for {{USER_NAME}}');
    await page.type('#prompt-note', 'shorter');
    await page.click('[data-testid="prompt-save"]');
    await expectToast(s, /Saved/);
    await waitFor(async () => (await versions()).length === 2, { what: 'two versions' });
    const v = await versions();
    if (!/shorter/.test(v[0]) || !/Live/.test(v[0]) || /Live/.test(v[1])) throw new Error(`versions ${JSON.stringify(v)}`);
    await page.type('#prompt-tags', 'daily,');
    await page.click('[data-testid="prompt-save"]');
    await sleep(300);
    await s.idle();
    const p = await seed.call('GET', `/api/v1/prompts/${standup.id}`);
    if (p.version !== 3 || p.tags.join() !== 'team,daily') throw new Error(`after tags: ${p.version} ${p.tags}`);
    const list = await seed.call('GET', `/api/v1/prompts/${standup.id}/versions`);
    if (list.items.length !== 2) throw new Error(`${list.items.length} versions after a tags-only change`);
    if ((await versions()).length !== 2) throw new Error('the page shows another version');
  });

  await s.step('PROMPT-6 restore an older version', async () => {
    await clearToasts(s);
    await page.$eval('[data-testid="prompt-version"]:nth-child(2) summary', (e) => e.click());
    await expectText(s, /Yesterday: \{\{yesterday\}\}/);
    await s.idle();
    await shots(s, SHOTS, 'prompts-tools-prompt-versions', {
      prepare: async () => page.$eval('[data-testid="prompt-history"]', (e) => e.scrollIntoView({ block: 'start' })),
    });
    await clickNamed(s, 'Restore "first draft"');
    await expectToast(s, /"first draft" is live again/);
    await waitFor(async () => (await page.$eval('#prompt-content', (e) => e.value)).includes('{{yesterday}}'), { what: 'restored text in the form' });
    const p = await seed.call('GET', `/api/v1/prompts/${standup.id}`);
    const list = await seed.call('GET', `/api/v1/prompts/${standup.id}/versions`);
    const first = list.items.find((v) => v.note === 'first draft');
    if (p.liveVersionId !== first.id || list.items.length !== 2) throw new Error('restore did not make the first version live');
    await waitFor(async () => /Live/.test((await versions())[1]), { what: 'Live on the restored version' });
    standup = p;
  });

  await s.step('PROMPT-7 delete a version that is not live; the live one offers no delete and the server refuses it', async () => {
    const live = (await versions()).findIndex((v) => /Live/.test(v));
    if (await hasNamed(s, 'Delete "first draft"')) throw new Error('the live version offers Delete');
    await clickNamed(s, 'Delete "shorter"');
    await confirm(s);
    await expectToast(s, /Version deleted/);
    await waitFor(async () => (await versions()).length === 1, { what: 'one version left' });
    if (live < 0) throw new Error('no live version shown');
    let status = 0;
    try {
      await seed.call('DELETE', `/api/v1/prompts/${standup.id}/versions/${standup.liveVersionId}`);
    } catch (e) {
      status = e.status;
      if (e.code !== 'prompts.version_live') throw e;
    }
    if (status !== 409) throw new Error(`deleting the live version answered ${status}`);
  });

  await s.step('PROMPT-12 someone else saves in between: 412, the page offers their version', async () => {
    s.expectHttp(412, new RegExp(`^/api/v1/prompts/${standup.id}$`), 'PATCH');
    await s.goto(`/workspace/prompts/${standup.id}`, { waitFor: '#prompt-content' });
    await seed.call('PATCH', `/api/v1/prompts/${standup.id}`, { content: 'Changed on another device' });
    await fill(s, '#prompt-content', 'My local edit');
    await page.click('[data-testid="prompt-save"]');
    await page.waitForSelector('[data-testid="prompt-conflict"]', { visible: true });
    await expectText(s, /Someone else changed this prompt/);
    await s.idle();
    // The phone size reloads the page (and the conflict with it): the desktop screenshot only.
    await page.screenshot({ path: `${SHOTS}/prompts-tools-prompt-conflict-1440.png` });
    await page.click('[data-testid="prompt-reload"]');
    await waitFor(async () => (await page.$eval('#prompt-content', (e) => e.value)) === 'Changed on another device', { what: 'their version loaded' });
    await waitFor(async () => (await count(s, '[data-testid="prompt-conflict"]')) === 0, { what: 'the conflict notice to go' });
  });

  await s.step('editor screen: look, accessibility, no sideways scroll', async () => {
    await s.goto(`/workspace/prompts/${standup.id}`, { waitFor: '#prompt-content' });
    await s.idle();
    await clearToasts(s);
    await shots(s, SHOTS, 'prompts-tools-prompt-editor');
    await axe(s, 'prompt editor');
    await noSidewaysScroll(s, 'prompt editor');
  });

  await s.step('seed: 34 more prompts through the API (tags, one turned off)', async () => {
    for (let i = 1; i <= 34; i++) {
      const n = String(i).padStart(2, '0');
      await seed.call('POST', '/api/v1/prompts', {
        command: `note-${n}`,
        name: `Note ${n}`,
        content: i === 7 ? 'Explain the zebra crossing rules' : `Body ${n}`,
        tags: i % 5 === 0 ? ['weekly'] : [],
        active: i !== 3,
      });
    }
  });

  await s.step('PROMPT-14 the list pages through every prompt once, newest first', async () => {
    await s.goto('/workspace/prompts', { waitFor: ROW });
    await waitFor(async () => (await count(s, ROW)) === 30, { what: 'first page of 30' });
    const first = await rows();
    if (first[0] !== 'note-34') throw new Error(`first row ${first[0]}`);
    await page.click('[data-testid="prompts-more"]');
    await waitFor(async () => (await count(s, ROW)) === 35, { what: 'all 35 prompts' });
    const all = await rows();
    if (new Set(all).size !== 35 || all[34] !== 'standup') throw new Error(`rows ${all.join(' ')}`);
    await s.idle();
    await toTop(s);
    await shots(s, SHOTS, 'prompts-tools-prompts-list');
    await axe(s, 'prompts list');
    await noSidewaysScroll(s, 'prompts list');
  });

  await s.step('PROMPT-15 search from two characters: name, command and text', async () => {
    const before = await count(s, ROW);
    await page.type('#prompts-search', 'z');
    await expectText(s, /Type at least 2 characters/);
    await sleep(400);
    if ((await count(s, ROW)) !== before) throw new Error('one character filtered the list');
    await page.type('#prompts-search', 'ebra');
    await waitFor(async () => (await rows()).join() === 'note-07', { what: 'full-text match' });
    await fill(s, '#prompts-search', 'stand');
    await waitFor(async () => (await rows()).join() === 'standup', { what: 'command match' });
    await fill(s, '#prompts-search', 'nothing-like-this');
    await expectText(s, /No prompts match/);
    await fill(s, '#prompts-search', '');
    await waitFor(async () => (await count(s, ROW)) === 30, { what: 'list back' });
  });

  await s.step('PROMPT-9 / PROMPT-18 filters: off only, a tag, sort by name', async () => {
    await choose(s, '#prompts-active', 'Off');
    await waitFor(async () => (await rows()).join() === 'note-03', { what: 'only the off prompt' });
    await choose(s, '#prompts-active', 'Any');
    await choose(s, '#prompts-tag', 'weekly');
    await waitFor(async () => (await rows()).join() === 'note-30,note-25,note-20,note-15,note-10,note-05', { what: '#weekly prompts' });
    await choose(s, '#prompts-tag', '');
    await choose(s, '#prompts-sort', 'Name');
    await waitFor(async () => (await rows())[0] === 'standup', { what: 'sorted by name (Daily standup first)' });
    const r = await rows();
    if (r[1] !== 'note-01') throw new Error(`name order ${r.slice(0, 3)}`);
    await choose(s, '#prompts-ownership', 'Shared');
    await expectText(s, /No prompts match/);
    await choose(s, '#prompts-ownership', 'Mine');
    await waitFor(async () => (await count(s, ROW)) === 30, { what: 'mine' });
    await choose(s, '#prompts-ownership', 'All');
    await choose(s, '#prompts-sort', 'Updated');
  });

  await s.step('turn a prompt off and on from the list', async () => {
    await waitFor(async () => (await rows())[0] === 'note-34', { what: 'default order' });
    await clickNamed(s, 'Use /note-34 in chats');
    await expectToast(s, /\/note-34 is off/);
    if ((await seed.call('GET', '/api/v1/prompts?q=note-34')).items[0].active !== false) throw new Error('still on');
    await waitFor(async () => (await switchState(s, 'Use /note-34 in chats')) === false, { what: 'switch off' });
    await clickNamed(s, 'Use /note-34 in chats');
    await expectToast(s, /\/note-34 is on/);
  });

  let exported;
  await s.step('export downloads atrium.prompts.v1 with the live versions', async () => {
    const download = await captureDownloads(s);
    await page.click('[data-testid="prompts-export"]');
    const file = await download(/^atrium-prompts-\d{4}-\d\d-\d\d\.json$/);
    exported = JSON.parse(file.text);
    if (exported.format !== 'atrium.prompts.v1' || exported.items.length !== 35) throw new Error(`export ${exported.format} ${exported.items.length}`);
    const su = exported.items.find((i) => i.command === 'standup');
    if (su.content !== 'Changed on another device') throw new Error('not the live version');
  });

  await s.step('PROMPT-13 import: clashing commands get -2, the page says which', async () => {
    const file = JSON.stringify({ format: 'atrium.prompts.v1', items: [exported.items.find((i) => i.command === 'standup'), { command: 'fresh-one', name: 'Fresh', content: 'New {{topic}}', tags: ['x'] }] });
    await uploadFile(s, '[data-testid="prompts-import-file"]', 'prompts.json', file);
    await page.waitForSelector('[data-testid="prompts-import-result"]', { visible: true });
    await expectText(s, /Imported 2 prompts\. Renamed because you already use them: \/standup → \/standup-2\./);
    await waitFor(async () => (await rows()).includes('standup-2'), { what: 'imported rows' });
    const fresh = (await seed.call('GET', '/api/v1/prompts?q=fresh-one')).items[0];
    if (fresh.content !== 'New {{topic}}' || fresh.access.everyone !== 'none') throw new Error('import not private/verbatim');
    await uploadFile(s, '[data-testid="prompts-import-file"]', 'wrong.json', '{"format":"atrium.tool_servers.v1","items":[]}');
    await expectText(s, /prompts import needs atrium\.prompts\.v1/);
  });

  await s.step('delete a prompt from the list (all its versions go)', async () => {
    await clickNamed(s, 'Delete /fresh-one');
    await confirm(s);
    await expectToast(s, /Prompt \/fresh-one deleted/);
    await waitFor(async () => !(await rows()).includes('fresh-one'), { what: 'row gone' });
    if ((await seed.call('GET', '/api/v1/prompts?q=fresh-one')).items.length) throw new Error('still stored');
  });

  await s.step('delete from the editor', async () => {
    const p = (await seed.call('GET', '/api/v1/prompts?q=standup-2')).items[0];
    await s.goto(`/workspace/prompts/${p.id}`, { waitFor: '[data-testid="prompt-delete"]' });
    await page.click('[data-testid="prompt-delete"]');
    await confirm(s);
    await waitPath(s, /\/workspace\/prompts$/);
    await expectToast(s, /Prompt \/standup-2 deleted/);
    s.expectHttp(404, new RegExp(`^/api/v1/prompts/${p.id}$`), 'GET');
    await s.goto(`/workspace/prompts/${p.id}`, { waitFor: '[data-testid="sidebar"]' });
    await expectText(s, /Prompt not found/);
    await expectNoText(s, /Something went wrong/);
  });

  await finish(s);
} catch (err) {
  await finish(s, err);
}
