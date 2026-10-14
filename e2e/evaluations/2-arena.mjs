// evaluations e2e (2/3): arena chats (features/models.md rules 40–45, features/evaluations.md rules 6–8). The user picks
// an arena model, the reply names only the arena (ARENA-6), rating it reveals the model that answered (EVAL-9), and
// removing the rating does not hide it again; two arena replies to one question rated up and down become a blind
// comparison (EVAL-10). Regenerating an arena reply for a second opinion is a backend gap (ARENA-5).
//
//   ATRIUM_MODELS_ARENA_ENABLED=true scripts/backend.sh 22580 start && node e2e/evaluations/2-arena.mjs http://127.0.0.1:22580
import { axe, finish, launch, noSidewaysScroll, seeder, shots, signIn, sleep, waitFor, waitPath } from '../lib.mjs';
import { SHOTS, clickIn, ratingOf, reply, sel, textOf, thread, waitPressed } from './lib/eval.mjs';

const s = await launch(process.argv[2], { tag: 'evaluations:arena', out: SHOTS });
const { page } = s;

/** Type a question and send it (Enter on a desktop). */
async function ask(text) {
  await page.waitForSelector('#composer-input:not([disabled])', { visible: true });
  await page.click('#composer-input');
  await page.type('#composer-input', text);
  await page.keyboard.press('Enter');
}

/** The finished replies on screen (id, model label). */
const replies = () =>
  page.$$eval(sel.ai, (els) =>
    els.map((e) => ({ id: e.dataset.messageId, status: e.dataset.status, model: e.querySelector('[data-testid="message-model"]')?.textContent.trim() })),
  );

try {
  const seed = await seeder(s.BASE);
  await seed.shareModels(['mock', 'mock-reasoner', 'mock-tools']);
  await seed.settings('tasks', { tagsEnabled: false, followUpsEnabled: false });
  // An arena over two models, and two single-candidate arenas so one question can get answers from both, blind.
  await seed.call('POST', '/api/v1/models', { kind: 'arena', id: 'blind', name: 'Blind test', arena: { candidateModelIds: ['mock', 'mock-reasoner'] } });
  await seed.call('POST', '/api/v1/models', { kind: 'arena', id: 'duel-a', name: 'Duel A', arena: { candidateModelIds: ['mock'] } });
  await seed.call('POST', '/api/v1/models', { kind: 'arena', id: 'duel-b', name: 'Duel B', arena: { candidateModelIds: ['mock-reasoner'] } });
  const ann = await seed.user({ name: 'Ann Arena' });
  let chatId;
  let answer;

  await s.step('pick the arena in the model picker and ask: the reply names only the arena (ARENA-6)', async () => {
    await signIn(s, ann);
    await page.waitForSelector('[data-testid="model-picker"]', { visible: true });
    await page.click('[data-testid="model-picker"]');
    await page.waitForSelector('[data-testid="model-option"][data-model="blind"]', { visible: true });
    await page.click('[data-testid="model-option"][data-model="blind"]');
    await waitFor(async () => /Blind test/.test((await textOf(page, '[data-testid="model-picker"]')) || ''), { what: 'the arena picked' });
    await ask('Which is the tallest lighthouse?');
    await waitPath(s, /^\/c\/[0-9a-f-]{36}$/);
    chatId = new URL(page.url()).pathname.slice(3);
    await waitFor(async () => {
      const r = await replies();
      return r.length === 1 && r[0].status === 'completed' ? r : null;
    }, { what: 'the reply', timeout: 30000 });
    answer = (await replies())[0].id;
    const label = (await replies())[0].model;
    if (label !== 'Blind test') throw new Error(`model label ${label}`);
    const m = (await thread(seed, chatId, ann)).at(-1);
    if (m.model !== 'blind' || m.arena?.revealed !== false || m.arena?.actualModelId !== null) throw new Error(`stored ${JSON.stringify({ model: m.model, arena: m.arena })}`);
    await page.hover(reply(answer));
    await page.waitForSelector(`${reply(answer)} ${sel.hidden}`, { visible: true });
    if (await page.$(`${reply(answer)} ${sel.reveal}`)) throw new Error('revealed before rating');
    await s.idle();
    await shots(s, SHOTS, 'arena-hidden', {
      prepare: async () => {
        await page.waitForSelector(reply(answer), { visible: true });
        await page.hover(reply(answer));
        await sleep(150);
      },
    });
    await axe(s, 'arena hidden');
  });

  let actual;
  await s.step('EVAL-9: rating the arena reply reveals the model that answered', async () => {
    await clickIn(page, answer, 'evaluations-up');
    await page.waitForSelector(sel.dialog, { visible: true });
    const r = await waitFor(() => ratingOf(seed, chatId, answer, ann), { what: 'the rating' });
    if (!r.arena || r.modelId !== 'blind' || !['mock', 'mock-reasoner'].includes(r.actualModel.id)) throw new Error(`rating ${JSON.stringify(r)}`);
    actual = r.actualModel.id;
    await page.click(sel.done);
    await page.waitForSelector(sel.dialog, { hidden: true });
    await page.hover(reply(answer));
    await page.waitForSelector(`${reply(answer)} ${sel.reveal}`, { visible: true });
    const shown = await page.$eval(`${reply(answer)} ${sel.reveal}`, (e) => ({ id: e.dataset.modelId, text: e.textContent.trim() }));
    if (shown.id !== actual || shown.text !== `Answered by ${actual}`) throw new Error(`reveal shows ${JSON.stringify(shown)}, rated ${actual}`);
    const m = (await thread(seed, chatId, ann)).at(-1);
    if (m.arena?.revealed !== true || m.arena?.actualModelId !== actual) throw new Error(`message after rating: ${JSON.stringify(m.arena)}`);
    await s.idle();
    await shots(s, SHOTS, 'arena-revealed', {
      prepare: async () => {
        await page.waitForSelector(reply(answer), { visible: true });
        await page.hover(reply(answer));
        await page.waitForSelector(`${reply(answer)} ${sel.reveal}`, { visible: true });
        await sleep(150);
      },
    });
    await axe(s, 'arena revealed');
    await noSidewaysScroll(s, 'arena revealed');
  });

  await s.step('EVAL-9: removing the rating does not hide the model again, also after a reload', async () => {
    await clickIn(page, answer, 'evaluations-up');
    await page.waitForSelector(sel.dialog, { visible: true });
    await page.click(sel.remove);
    await page.waitForSelector(sel.dialog, { hidden: true });
    await waitPressed(page, answer, 'up', 'false');
    await page.hover(reply(answer));
    await page.waitForSelector(`${reply(answer)} ${sel.reveal}`, { visible: true });
    if ((await ratingOf(seed, chatId, answer, ann)) !== null) throw new Error('not removed');
    const m = (await thread(seed, chatId, ann)).at(-1);
    if (m.arena?.actualModelId !== actual) throw new Error(`hidden again: ${JSON.stringify(m.arena)}`);
    await s.goto(`/c/${chatId}`, { waitFor: reply(answer) });
    await s.idle();
    await page.hover(reply(answer));
    const shown = await page.waitForSelector(`${reply(answer)} ${sel.reveal}`, { visible: true });
    if ((await shown.evaluate((e) => e.dataset.modelId)) !== actual) throw new Error('the reload shows another model');
  });

  await s.step('EVAL-10: two arena answers to one question, rated up and down, become a blind comparison', async () => {
    const chat = await seed.call('POST', '/api/v1/chats', { models: ['duel-a', 'duel-b'] }, ann);
    const sent = await seed.call('POST', `/api/v1/chats/${chat.id}/messages`, { parentId: null, content: 'Name a famous lighthouse.', models: ['duel-a', 'duel-b'] }, ann);
    await seed.waitRun(sent.run.id, ann);
    const [a, b] = sent.run.messageIds;
    await s.goto(`/c/${chat.id}`, { waitFor: '[data-testid="message-compare"]' });
    await s.idle();
    for (const id of [a, b]) {
      await page.waitForSelector(`${reply(id)} ${sel.hidden}`, { visible: true });
    }
    const labels = await page.$$eval('[data-testid="message-compare"] [data-testid="message-model"]', (l) => l.map((e) => e.textContent.trim()));
    if (JSON.stringify(labels.sort()) !== '["Duel A","Duel B"]') throw new Error(`labels ${labels}`);
    await clickIn(page, a, 'evaluations-up');
    await page.waitForSelector(sel.dialog, { visible: true });
    await page.click(sel.done);
    await page.waitForSelector(sel.dialog, { hidden: true });
    await clickIn(page, b, 'evaluations-down');
    await page.waitForSelector(sel.dialog, { visible: true });
    await page.click(sel.done);
    await page.waitForSelector(sel.dialog, { hidden: true });
    await waitFor(async () => (await page.$(`${reply(a)} ${sel.reveal}`)) && (await page.$(`${reply(b)} ${sel.reveal}`)), { what: 'both revealed' });
    const ids = await page.$$eval(`[data-testid="message-compare"] ${sel.reveal}`, (l) => l.map((e) => e.dataset.modelId));
    if (JSON.stringify(ids) !== '["mock","mock-reasoner"]') throw new Error(`revealed ${ids}`);
    const ra = await ratingOf(seed, chat.id, a, ann);
    const rb = await ratingOf(seed, chat.id, b, ann);
    if (ra.comparisons.length !== 1 || ra.comparisons[0].outcome !== 'win' || ra.comparisons[0].opponentModel.id !== 'mock-reasoner') throw new Error(`a: ${JSON.stringify(ra.comparisons)}`);
    if (rb.comparisons.length !== 1 || rb.comparisons[0].outcome !== 'loss') throw new Error(`b: ${JSON.stringify(rb.comparisons)}`);
    await shots(s, SHOTS, 'arena-compare', {
      prepare: async () => {
        await page.waitForSelector('[data-testid="message-compare"]', { visible: true });
        await sleep(200);
      },
    });
    await axe(s, 'arena compare');
    await noSidewaysScroll(s, 'arena compare');
  });

  // BACKEND-GAP ar-evaluations-1: regenerating an arena reply always reuses the candidate of its sibling instead of
  // picking an unused one (features/models.md rule 41, ARENA-5), so "regenerate for a second answer, rate both" never
  // forms a comparison. Re-enable when fixed.
  const BACKEND_GAP_AR_EVALUATIONS_1 = true;
  if (!BACKEND_GAP_AR_EVALUATIONS_1) {
    await s.step('ARENA-5/EVAL-10: regenerate an arena reply, rate both versions: two models, one comparison', async () => {
      await s.goto(`/c/${chatId}`, { waitFor: reply(answer) });
      await s.idle();
      await clickIn(page, answer, 'message-regenerate');
      await waitFor(async () => {
        const r = await replies();
        return r.length === 1 && r[0].id !== answer && r[0].status === 'completed';
      }, { what: 'the second answer', timeout: 30000 });
      const second = (await replies())[0].id;
      await clickIn(page, second, 'evaluations-down');
      await page.waitForSelector(sel.dialog, { visible: true });
      await page.click(sel.done);
      await page.waitForSelector(sel.dialog, { hidden: true });
      const r2 = await ratingOf(seed, chatId, second, ann);
      if (r2.actualModel.id === actual) throw new Error(`the regenerated answer reused ${actual}`);
      await seed.call('PUT', `/api/v1/chats/${chatId}/messages/${answer}/rating`, { value: 1 }, ann);
      const again = await ratingOf(seed, chatId, second, ann);
      if (again.comparisons.length !== 1 || again.comparisons[0].outcome !== 'loss') throw new Error(`comparisons ${JSON.stringify(again.comparisons)}`);
    });
  } else {
    console.error(`[${s.tag}] skipped: "ARENA-5/EVAL-10: regenerate an arena reply, rate both versions" (BACKEND-GAP ar-evaluations-1)`);
  }

  await finish(s);
} catch (err) {
  await finish(s, err);
}
