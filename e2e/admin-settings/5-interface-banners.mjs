// Admin › Settings › Interface and Banners on Atrium API v1: prompt suggestions (limits, order, none at all),
// defaults of people's own settings, banners (create, schedule, edit, reorder, turn off, delete) and what people see.
//
//   node e2e/admin-settings/5-interface-banners.mjs http://127.0.0.1:22460
import { axe, finish, launch, noSidewaysScroll, seeder, shots, signIn, sleep, waitFor } from '../lib.mjs';
import { SHOTS, choose, click, confirm, count, fieldError, fill, gone, openSection, save, setSwitch } from './helpers.js';

const s = await launch(process.argv[2], { tag: 'admin-interface', out: SHOTS });
const { page } = s;
const suggestions = async () => (await (await fetch(`${s.BASE}/api/v1/suggestions`, { headers: { Authorization: `Bearer ${s.userToken}` } })).json()).items;

/** Set a date/time input the way a person would (React sees the change). */
async function setDateTime(id, value) {
  await page.$eval(
    `#${id}`,
    (el, v) => {
      const setter = Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value').set;
      setter.call(el, v);
      el.dispatchEvent(new Event('input', { bubbles: true }));
    },
    value,
  );
}

/** A local `datetime-local` value `minutes` from now. */
function localIn(minutes) {
  const d = new Date(Date.now() + minutes * 60000);
  const two = (n) => String(n).padStart(2, '0');
  return `${d.getFullYear()}-${two(d.getMonth() + 1)}-${two(d.getDate())}T${two(d.getHours())}:${two(d.getMinutes())}`;
}

try {
  const seed = await seeder(s.BASE);
  const user = await seed.user({ name: 'Una User' });
  s.userToken = await seed.tokenOf(user);
  await signIn(s);

  await s.step('ADMIN-10 the built-in suggestions until an admin saves a list; then exactly that list, in order', async () => {
    const builtIn = await suggestions();
    if (!builtIn.length) throw new Error('no built-in suggestions');
    await openSection(s, 'interface');
    await waitFor(async () => (await count(s, '[data-testid^="as-suggestion-"][data-testid$="-remove"]')) === builtIn.length, { what: 'built-in shown' });
    while (await page.$('[data-testid="as-suggestion-0-remove"]')) await click(s, '[data-testid="as-suggestion-0-remove"]');
    for (const [title, prompt] of [['Weekly report', 'Write my weekly report from these notes:'], ['Explain code', 'Explain this code step by step:']]) {
      await click(s, '[data-testid="as-suggestion-add"]');
      const i = (await count(s, '[data-testid^="as-suggestion-"][data-testid$="-remove"]')) - 1;
      await fill(s, `as-suggestion-${i}-title`, title);
      await fill(s, `as-suggestion-${i}-prompt`, prompt);
    }
    await save(s, 'interface');
    const saved = await suggestions();
    if (JSON.stringify(saved.map((x) => x.title)) !== '["Weekly report","Explain code"]') throw new Error(JSON.stringify(saved));
    await page.click('[data-testid="as-suggestion-1"] button[aria-label="Move suggestion 2 up"]');
    await save(s, 'interface');
    if ((await suggestions())[0].title !== 'Explain code') throw new Error('order not saved');
    await shots(s, SHOTS, 'admin-settings-interface');
    await axe(s, 'interface');
    await noSidewaysScroll(s, 'interface');
  });

  await s.step('ADMIN-11 a suggestion needs a title and at most 4000 characters of prompt', async () => {
    await fill(s, 'as-suggestion-0-title', '');
    await page.$eval('#as-suggestion-1-prompt', (el, v) => {
      const setter = Object.getOwnPropertyDescriptor(HTMLTextAreaElement.prototype, 'value').set;
      setter.call(el, v);
      el.dispatchEvent(new Event('input', { bubbles: true }));
    }, 'x'.repeat(4001));
    await click(s, '[data-testid="as-interface-save"]');
    await waitFor(async () => !!(await fieldError(s, 'as-suggestion-0-title')) && /4000/.test((await fieldError(s, 'as-suggestion-1-prompt')) || ''), { what: 'both refused' });
    await click(s, '[data-testid="as-interface-discard"]');
  });

  await s.step('ADMIN-10 saving no suggestions at all: a new chat shows none', async () => {
    while (await page.$('[data-testid="as-suggestion-0-remove"]')) await click(s, '[data-testid="as-suggestion-0-remove"]');
    await save(s, 'interface');
    if ((await suggestions()).length !== 0) throw new Error('still suggestions');
  });

  await s.step('ADMIN-12 a default for people\'s own settings applies to those who chose nothing', async () => {
    await choose(s, 'as-default-sendWithEnter', 'false');
    await fill(s, 'as-default-systemPrompt', 'Answer briefly.');
    await save(s, 'interface');
    const mine = await seed.call('GET', '/api/v1/me/settings', undefined, user);
    if (mine.sendWithEnter !== false || mine.systemPrompt !== 'Answer briefly.') throw new Error(JSON.stringify({ e: mine.sendWithEnter, p: mine.systemPrompt }));
  });

  let banner;
  await s.step('ADMIN-13 a banner: added last, shown to everyone at once', async () => {
    await openSection(s, 'banners');
    const since = Date.now();
    await click(s, '[data-testid="as-banner-add"]');
    await page.waitForSelector('[data-testid="as-banner-dialog"]', { visible: true });
    await choose(s, 'as-banner-kind', 'warning');
    await fill(s, 'as-banner-title', 'Maintenance tonight');
    await fill(s, 'as-banner-content', 'Atrium is **down** from 22:00 to 23:00.');
    await page.waitForSelector('[data-testid="as-banner-preview"] strong');
    await sleep(600);
    await axe(s, 'banner dialog');
    await page.screenshot({ path: `${SHOTS}/admin-settings-banner-dialog-1440.png` });
    await click(s, '[data-testid="as-banner-save"]');
    await gone(s, '[data-testid="as-banner-dialog"]');
    await page.waitForSelector('[data-testid="as-banner-row"]');
    const mine = await seed.call('GET', '/api/v1/banners', undefined, user);
    banner = mine.items.find((b) => b.title === 'Maintenance tonight');
    if (!banner || banner.kind !== 'warning' || banner.position !== 0) throw new Error(JSON.stringify(mine));
    await s.frame((f) => f.event === 'banners.changed', { since });
  });

  await s.step('ADMIN-14 a scheduled banner is not shown yet', async () => {
    await click(s, '[data-testid="as-banner-add"]');
    await fill(s, 'as-banner-title', 'Coming soon');
    await setDateTime('as-banner-starts', localIn(120));
    await setDateTime('as-banner-ends', localIn(60));
    await click(s, '[data-testid="as-banner-save"]');
    await waitFor(async () => /after the start/.test((await fieldError(s, 'as-banner-ends')) || ''), { what: 'end after start' });
    await setDateTime('as-banner-ends', localIn(240));
    await click(s, '[data-testid="as-banner-save"]');
    await gone(s, '[data-testid="as-banner-dialog"]');
    await waitFor(async () => (await count(s, '[data-testid="as-banner-row"]')) === 2, { what: 'two banners' });
    const scheduled = await page.$$eval('[data-testid="as-banner-status"]', (els) => els.map((e) => e.innerText));
    if (!scheduled.some((x) => /Scheduled/.test(x))) throw new Error(`statuses ${scheduled}`);
    const mine = await seed.call('GET', '/api/v1/banners', undefined, user);
    if (mine.items.some((b) => b.title === 'Coming soon')) throw new Error('a scheduled banner is shown');
    await shots(s, SHOTS, 'admin-settings-banners');
    await axe(s, 'banners');
  });

  await s.step('ADMIN-16 reorder: the scheduled one first', async () => {
    await page.click('[data-testid="as-banner-row"]:nth-child(2) button[aria-label="Move Coming soon up"]');
    await waitFor(async () => (await seed.call('GET', '/api/v1/banners?scope=all')).items[0].title === 'Coming soon', { what: 'reordered' });
  });

  await s.step('ADMIN-15 an edit shows the banner again to people who closed it', async () => {
    await click(s, `[data-testid="as-banner-row"][data-id="${banner.id}"] [data-testid="as-banner-edit"]`);
    await fill(s, 'as-banner-title', 'Maintenance tonight, 22:00');
    await click(s, '[data-testid="as-banner-save"]');
    await gone(s, '[data-testid="as-banner-dialog"]');
    const after = (await seed.call('GET', `/api/v1/banners/${banner.id}`));
    if (!(Date.parse(after.updatedAt) > Date.parse(banner.updatedAt))) throw new Error('updatedAt did not move');
  });

  await s.step('turn a banner off, then delete it', async () => {
    await setSwitch(s, `[data-testid="as-banner-row"][data-id="${banner.id}"]`, 'Show Maintenance tonight, 22:00', false);
    await waitFor(async () => !(await seed.call('GET', '/api/v1/banners', undefined, user)).items.some((b) => b.id === banner.id), { what: 'off for users' });
    await click(s, `[data-testid="as-banner-row"][data-id="${banner.id}"] [data-testid="as-banner-delete"]`);
    await confirm(s);
    await gone(s, `[data-testid="as-banner-row"][data-id="${banner.id}"]`);
    if ((await seed.call('GET', '/api/v1/banners?scope=all')).items.length !== 1) throw new Error('not deleted');
  });
} catch (e) {
  await finish(s, e);
}
await finish(s);
