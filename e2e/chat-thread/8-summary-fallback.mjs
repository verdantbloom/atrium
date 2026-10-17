// chat-thread e2e (8): when summarising fails, the reply still comes, the oldest messages are left out and the reply
// says why (features/context-usage.md rule 25, CTX-18). The summary times out: `runs.contextSummary.timeoutSeconds`
// is 5 and the mock writes slowly (8-summary-fallback.env).
import { finish, launch, seeder, signIn, waitFor } from '../lib.mjs';
import { importChat, sel, send, waitReplies } from './lib/thread.mjs';
import { USAGE_FAILS } from './lib/usage.mjs';

const s = await launch(process.argv[2], { tag: 'chat-thread:summary-fallback', out: USAGE_FAILS });
const { page } = s;

try {
  const seed = await seeder(s.BASE);
  await seed.shareModels(['mock', 'mock-reasoner', 'mock-tools']);
  await seed.settings('tasks', { titleEnabled: false, tagsEnabled: false, followUpsEnabled: false });
  await seed.settings('runs', { contextSummary: { timeoutSeconds: 5 } });
  await seed.call('PATCH', '/api/v1/models/mock', { params: { contextWindow: 4000 } });
  const ann = await seed.user({ name: 'Ann Fallback' });
  const long = (i) => `Day ${i}: harbour, cliff path, lighthouse, quarry, the spring below the ridge, the hut before dark. `.repeat(12);
  const chatId = await importChat(seed, ann, { title: 'Coast walk', turns: Array.from({ length: 12 }, (_, i) => [`What about day ${i + 1}?`, long(i + 1)]) });

  await s.step('sign in', () => signIn(s, ann));

  await s.step('CTX-18: the summary times out; the reply completes without the oldest messages and says why', async () => {
    const ctx = await seed.call('GET', `/api/v1/chats/${chatId}/context`, undefined, ann);
    if (ctx.nextAction !== 'summarize') throw new Error(`nextAction ${ctx.nextAction}`);
    await s.goto(`/c/${chatId}`, { waitFor: sel.ai });
    await send(s, 'Which day is the hardest?');
    await waitReplies(s, 13, { timeout: 60000 });
    const warning = await page.waitForSelector('[data-testid="message-warnings"] [data-code="context_truncated"]', { visible: true, timeout: 10000 });
    const text = await warning.evaluate((e) => e.textContent);
    if (!text.startsWith('Summarising earlier messages failed, so the oldest messages were left out')) throw new Error(`warning: ${text}`);
    const last = (await seed.call('GET', `/api/v1/chats/${chatId}/thread`, undefined, ann)).items.at(-1);
    if (last.status !== 'completed') throw new Error(`reply ${last.status}`);
    if ((await seed.call('GET', `/api/v1/chats/${chatId}/context/summary`, undefined, ann)).items.length) throw new Error('a summary was stored');
    await waitFor(async () => !(await page.$('[data-testid="summary-divider"]')), { what: 'no divider' });
  });
} catch (err) {
  await finish(s, err);
}
await finish(s);
