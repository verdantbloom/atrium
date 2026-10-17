// Admin › Settings › Conversations: automatic summaries of older messages (`runs.contextSummary`,
// features/context-usage.md rule 19): the stored values load, are checked against the spec's limits, are saved as
// a merge patch, and "the task model" is sent as null.
import { axe, finish, launch, noSidewaysScroll, seeder, signIn, waitFor } from '../lib.mjs';
import { USAGE_FAILS } from '../chat-thread/lib/usage.mjs';
import { choose, fieldError, fill, openSection, save, setSwitch, switchState, valueOf } from './helpers.js';

const s = await launch(process.argv[2], { tag: 'admin-conversations', out: USAGE_FAILS });
const F = 'as-conversations-contextsummary';
const scope = '[data-testid="as-conv-summaries"]';

try {
  const seed = await seeder(s.BASE);
  await seed.shareModels(['mock']);
  await signIn(s);

  await s.step('the section shows the stored values', async () => {
    const stored = (await seed.call('GET', '/api/v1/admin/settings/runs')).contextSummary;
    await openSection(s, 'conversations');
    if ((await switchState(s, scope, 'Summarise long conversations')) !== stored.enabled) throw new Error('enabled');
    if ((await valueOf(s, `${F}-triggerpercent`)) !== String(stored.triggerPercent)) throw new Error('trigger');
    if ((await valueOf(s, `${F}-keeprecenttokens`)) !== (stored.keepRecentTokens == null ? '' : String(stored.keepRecentTokens))) throw new Error('keep recent');
    if ((await valueOf(s, `${F}-model`)) !== (stored.model ?? '')) throw new Error('model');
    if ((await valueOf(s, `${F}-maxsummarytokens`)) !== String(stored.maxSummaryTokens)) throw new Error('max');
    if ((await valueOf(s, `${F}-timeoutseconds`)) !== String(stored.timeoutSeconds)) throw new Error('timeout');
    await axe(s, 'admin-conversations-section');
    await noSidewaysScroll(s, 'admin-conversations-section', [320, 390, 1440]);
  });

  await s.step('limits are checked before anything is sent', async () => {
    await fill(s, `${F}-triggerpercent`, '5');
    await s.page.click('[data-testid="as-conversations-save"]');
    await waitFor(async () => (await fieldError(s, `${F}-triggerpercent`)) === 'Must be 10 or more.', { what: 'the trigger error' });
    await fill(s, `${F}-maxsummarytokens`, '9000');
    await s.page.click('[data-testid="as-conversations-save"]');
    await waitFor(async () => (await fieldError(s, `${F}-maxsummarytokens`)) === 'Must be 8000 or less.', { what: 'the length error' });
  });

  await s.step('saved: trigger, kept recent part, model, length, time limit', async () => {
    await fill(s, `${F}-triggerpercent`, '70');
    await fill(s, `${F}-keeprecenttokens`, '600');
    await choose(s, `${F}-model`, 'mock');
    await fill(s, `${F}-maxsummarytokens`, '900');
    await fill(s, `${F}-timeoutseconds`, '30');
    await save(s, 'conversations');
    const c = (await seed.call('GET', '/api/v1/admin/settings/runs')).contextSummary;
    if (c.triggerPercent !== 70 || c.keepRecentTokens !== 600 || c.model !== 'mock' || c.maxSummaryTokens !== 900 || c.timeoutSeconds !== 30) throw new Error(JSON.stringify(c));
  });

  await s.step('empty keep-recent and the default model are sent as null; the switch turns summaries off', async () => {
    await fill(s, `${F}-keeprecenttokens`, '');
    await choose(s, `${F}-model`, '');
    await setSwitch(s, scope, 'Summarise long conversations', false);
    await save(s, 'conversations');
    const c = (await seed.call('GET', '/api/v1/admin/settings/runs')).contextSummary;
    if (c.keepRecentTokens !== null || c.model !== null || c.enabled !== false) throw new Error(JSON.stringify(c));
    // A reload shows what was saved.
    await openSection(s, 'conversations');
    if ((await switchState(s, scope, 'Summarise long conversations')) !== false) throw new Error('the switch after a reload');
    if ((await valueOf(s, `${F}-triggerpercent`)) !== '70') throw new Error('trigger after a reload');
  });
} catch (err) {
  await finish(s, err);
}
await finish(s);
