// evaluations e2e (3/3): Admin › Evaluations (features/evaluations.md rules 9–15). The Elo leaderboard after blind
// comparisons (EVAL-11, EVAL-13) with its win-rate interval, minimum comparisons (EVAL-16), a time range, thumbs
// counts of non-arena replies (EVAL-17); the ratings list with model, value and arena filters (EVAL-19, EVAL-20) and a
// person's ratings; one rating with its snapshot (EVAL-21) and after the chat is deleted; ratings by tag; the JSON
// Lines export (EVAL-24); the admin views while the feature is off (EVAL-26); deleting one rating, a model's ratings and
// all of them (EVAL-23); and a non-admin kept out.
//
//   ATRIUM_MODELS_ARENA_ENABLED=true scripts/backend.sh 22580 start && node e2e/evaluations/3-admin.mjs http://127.0.0.1:22580
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { axe, finish, launch, noSidewaysScroll, retype, seeder, shots, signIn, signOut, sleep, waitFor, waitPath } from '../lib.mjs';
import { SHOTS, textOf } from './lib/eval.mjs';

const s = await launch(process.argv[2], { tag: 'evaluations:admin', out: SHOTS });
const { page } = s;
const BASE = '/admin/evaluations';

/** Leaderboard rows on screen: model id, rank, Elo, W/L/T. */
const board = () =>
  page.$$eval('[data-testid="evaluations-board-row"]', (rows) =>
    rows.map((r) => ({
      id: r.dataset.modelId,
      rank: Number(r.querySelector('[data-testid="evaluations-rank"]').textContent),
      elo: Number(r.querySelector('[data-testid="evaluations-elo"]').textContent),
      wlt: r.querySelector('[data-testid="evaluations-wlt"]').textContent.trim(),
      thumbs: r.querySelector('[data-testid="evaluations-thumbs"]').textContent.trim(),
      ci: r.querySelector('[data-testid="evaluations-confidence"]').textContent.trim(),
    })),
  );
const rowIds = () => page.$$eval('[data-testid="evaluations-row"]', (l) => l.map((e) => e.dataset.ratingId));
const waitBoard = (pred, what) =>
  waitFor(async () => {
    const rows = await board();
    return pred(rows) ? rows : null;
  }, { what });
const waitRows = (want, what) =>
  waitFor(async () => {
    const ids = await rowIds();
    return JSON.stringify([...ids].sort()) === JSON.stringify([...want].sort());
  }, { what: what || `rows ${want.length}` });
const select = async (id, value) => {
  await page.select(`#${id}`, value);
  await s.idle(300);
};

try {
  const seed = await seeder(s.BASE);
  await seed.shareModels(['mock', 'mock-reasoner', 'mock-tools']);
  await seed.settings('tasks', { tagsEnabled: false, followUpsEnabled: false });
  for (const [id, cand] of [['duel-a', 'mock'], ['duel-b', 'mock-reasoner'], ['duel-c', 'mock-tools']]) {
    await seed.call('POST', '/api/v1/models', { kind: 'arena', id, name: `Duel ${id.slice(-1).toUpperCase()}`, arena: { candidateModelIds: [cand] } });
  }
  const ann = await seed.user({ name: 'Ann Lee' });
  const bob = await seed.user({ name: 'Bob Stone' });
  const ratings = {};

  /** One question to two arenas at once; the answers rated with `values` (and `extra` fields per answer). */
  async function duel(as, models, question, values, extra = [{}, {}]) {
    const chat = await seed.call('POST', '/api/v1/chats', { models }, as);
    const sent = await seed.call('POST', `/api/v1/chats/${chat.id}/messages`, { parentId: null, content: question, models }, as);
    await seed.waitRun(sent.run.id, as);
    const out = [];
    for (const [i, id] of sent.run.messageIds.entries()) {
      out.push(await seed.call('PUT', `/api/v1/chats/${chat.id}/messages/${id}/rating`, { value: values[i], ...extra[i] }, as));
    }
    return { chat, ratings: out };
  }

  // A beats B, then later B beats C (EVAL-13): mock 1016, mock-reasoner 1001, mock-tools 983.
  const d1 = await duel(ann, ['duel-a', 'duel-b'], 'When was the Eddystone lighthouse built?', [1, -1], [
    { reasons: ['accurate'], tags: ['dates'] },
    { reasons: ['inaccurate', 'other'], tags: ['Dates', 'history'], comment: 'The year is wrong.' },
  ]);
  ratings.annWin = d1.ratings[0];
  ratings.annLoss = d1.ratings[1];
  await sleep(20);
  const d2 = await duel(bob, ['duel-b', 'duel-c'], 'Who keeps a lighthouse?', [1, -1], [{}, { reasons: ['too_short'] }]);
  ratings.bobWin = d2.ratings[0];
  ratings.bobLoss = d2.ratings[1];
  // EVAL-17: thumbs of non-arena replies count too.
  const plain = await seed.chat({ model: 'mock', message: 'Why are lighthouses striped?' }, ann);
  ratings.plain = await seed.call('PUT', `/api/v1/chats/${plain.id}/messages/${plain.activeLeafId}/rating`, { value: 1, tags: ['history'] }, ann);
  const all = Object.values(ratings).map((r) => r.id);

  await s.step('a non-admin cannot open Admin › Evaluations', async () => {
    await signIn(s, ann);
    await s.goto(BASE);
    await waitFor(async () => /Admins only|Not found/i.test(await page.evaluate(() => document.body.innerText)), { what: 'refused' });
    if (await page.$('[data-testid="evaluations-admin"]')) throw new Error('the admin page rendered for a user');
    await signOut(s);
  });

  await s.step('EVAL-11/EVAL-13: the leaderboard ranks the models from blind comparisons', async () => {
    await signIn(s);
    await s.goto(BASE, { waitFor: '[data-testid="evaluations-board"]' });
    const rows = await waitBoard((r) => r.length === 3, 'three models');
    const got = rows.map((r) => [r.id, r.rank, r.elo, r.wlt]);
    const want = [
      ['mock', 1, 1016, '1 / 0 / 0'],
      ['mock-reasoner', 2, 1001, '1 / 1 / 0'],
      ['mock-tools', 3, 983, '0 / 1 / 0'],
    ];
    if (JSON.stringify(got) !== JSON.stringify(want)) throw new Error(`board ${JSON.stringify(got)}`);
    // EVAL-17: thumbs count arena and non-arena ratings of the model.
    if (rows[0].thumbs !== '2 / 0') throw new Error(`mock thumbs ${rows[0].thumbs}`);
    // One comparison: 100 % with a wide interval and low confidence.
    if (!/^100% \(21%–100%\)\s*low confidence$/.test(rows[0].ci)) throw new Error(`interval ${rows[0].ci}`);
    const summary = await textOf(page, '[data-testid="evaluations-summary"]');
    if (!/^5 ratings · 2 blind comparisons · Elo from 1000, K 32/.test(summary)) throw new Error(`summary ${summary}`);
    const tab = await page.$eval('#evaluations-tab-leaderboard', (e) => e.getAttribute('aria-selected'));
    if (tab !== 'true') throw new Error('the leaderboard tab is not selected');
    await s.idle();
    await shots(s, SHOTS, 'admin-leaderboard');
    await axe(s, 'leaderboard');
    await noSidewaysScroll(s, 'leaderboard');
  });

  await s.step('EVAL-16: a minimum of 2 comparisons leaves one model, its rating unchanged', async () => {
    await retype(s, '#evaluations-min', '2');
    await waitBoard((r) => r.length === 1 && r[0].id === 'mock-reasoner' && r[0].elo === 1001 && r[0].rank === 1, 'only mock-reasoner');
    await retype(s, '#evaluations-min', '-3');
    await page.waitForSelector('#evaluations-min[aria-invalid="true"]');
    await page.$eval('#evaluations-min', (e) => e.select());
    await page.keyboard.press('Backspace');
    await waitBoard((r) => r.length === 3, 'all models again');
  });

  await s.step('time range: a range after every rating shows the empty leaderboard; "All time" brings it back', async () => {
    await select('evaluations-range', 'custom');
    await page.waitForSelector('#evaluations-from', { visible: true });
    const tomorrow = new Date(Date.now() + 86400000);
    const day = `${tomorrow.getFullYear()}-${String(tomorrow.getMonth() + 1).padStart(2, '0')}-${String(tomorrow.getDate()).padStart(2, '0')}`;
    await page.$eval('#evaluations-from', (e, v) => {
      Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value').set.call(e, v);
      e.dispatchEvent(new Event('input', { bubbles: true }));
    }, day);
    await waitFor(async () => /No models to rank yet/.test((await textOf(page, '[data-testid="evaluations-admin"]')) || ''), { what: 'the empty leaderboard' });
    await select('evaluations-range', '7d');
    await waitBoard((r) => r.length === 3, 'last 7 days: everything');
    await select('evaluations-range', 'all');
  });

  await s.step('EVAL-19: a model opens its ratings (chosen or actual model), newest first', async () => {
    await page.click('[data-testid="evaluations-board-row"][data-model-id="mock"] [data-testid="evaluations-board-model"]');
    await waitPath(s, /^\/admin\/evaluations\/ratings$/);
    await page.waitForSelector('[data-testid="evaluations-list"]', { visible: true });
    if ((await page.$eval('#evaluations-model', (e) => e.value)) !== 'mock') throw new Error('the model filter is not set');
    await waitRows([ratings.annWin.id, ratings.plain.id], 'the ratings of mock');
    const ids = await rowIds();
    if (ids[0] !== ratings.plain.id) throw new Error('not newest first');
    // The arena id finds the same arena rating.
    await select('evaluations-model', 'duel-a');
    await waitRows([ratings.annWin.id], 'the ratings of the arena duel-a');
    await select('evaluations-model', '');
    await waitRows(all, 'every rating');
  });

  await s.step('EVAL-20: value and arena filters', async () => {
    await select('evaluations-value', '-1');
    await waitRows([ratings.annLoss.id, ratings.bobLoss.id], 'thumbs down only');
    const marks = await page.$$eval('[data-testid="evaluations-row"] [data-testid="evaluations-value"]', (l) => l.map((e) => e.dataset.value));
    if (marks.some((v) => v !== '-1')) throw new Error(`marks ${marks}`);
    await select('evaluations-value', '');
    await select('evaluations-arena', 'false');
    await waitRows([ratings.plain.id], 'not arena');
    await select('evaluations-arena', 'true');
    await waitRows(all.filter((id) => id !== ratings.plain.id), 'arena only');
    await select('evaluations-arena', '');
    await waitRows(all);
    const row = await textOf(page, `[data-testid="evaluations-row"][data-rating-id="${ratings.annLoss.id}"]`);
    for (const want of ['Bad', 'Duel B (arena) → mock-reasoner', 'Ann Lee', 'Inaccurate', 'Other', 'Dates', 'history', 'The year is wrong.']) {
      if (!row.includes(want)) throw new Error(`row lacks "${want}": ${row}`);
    }
    await s.idle();
    await shots(s, SHOTS, 'admin-ratings');
    await axe(s, 'ratings');
    await noSidewaysScroll(s, 'ratings');
  });

  await s.step('EVAL-21: one rating with the snapshot of its question and reply; the person\'s ratings', async () => {
    await page.click(`[data-testid="evaluations-row"][data-rating-id="${ratings.annLoss.id}"] a`);
    await waitPath(s, new RegExp(`^/admin/evaluations/ratings/${ratings.annLoss.id}$`));
    await page.waitForSelector('[data-testid="evaluations-detail"]', { visible: true });
    const stored = await seed.call('GET', `/api/v1/ratings/${ratings.annLoss.id}`);
    const msg = await seed.call('GET', `/api/v1/chats/${d1.chat.id}/messages/${ratings.annLoss.messageId}`, undefined, ann);
    const q = await page.$eval('[data-testid="evaluations-snap-question"]', (e) => e.textContent);
    const r = await page.$eval('[data-testid="evaluations-snap-reply"]', (e) => e.textContent);
    if (q !== 'When was the Eddystone lighthouse built?' || q !== stored.snapshot.question) throw new Error(`question ${q}`);
    if (r !== msg.content || r !== stored.snapshot.reply) throw new Error('the reply snapshot differs from the reply');
    const model = await textOf(page, '[data-testid="evaluations-detail-model"]');
    if (model !== 'Arena Duel B, answered by mock-reasoner') throw new Error(`model ${model}`);
    const cmp = await textOf(page, '[data-testid="evaluations-detail-comparisons"]');
    if (cmp !== 'Lost to mock') throw new Error(`comparisons ${cmp}`);
    if ((await textOf(page, '[data-testid="evaluations-detail-reasons"]')) !== 'Inaccurate, Other') throw new Error('reasons');
    if ((await textOf(page, '[data-testid="evaluations-detail-comment"]')) !== 'The year is wrong.') throw new Error('comment');
    await s.idle();
    await shots(s, SHOTS, 'admin-rating-detail');
    await axe(s, 'rating detail');
    await noSidewaysScroll(s, 'rating detail');
    await page.click('[data-testid="evaluations-filter-user"]');
    await waitPath(s, /^\/admin\/evaluations\/ratings$/);
    await waitRows([ratings.annWin.id, ratings.annLoss.id, ratings.plain.id], "Ann's ratings");
    await page.click('[data-testid="evaluations-user-filter"] .ui-chip-remove');
    await waitRows(all);
  });

  await s.step('ratings by tag: tags grouped regardless of case, with good and bad per model', async () => {
    await page.click('#evaluations-tab-tags');
    await waitPath(s, /^\/admin\/evaluations\/tags$/);
    await page.waitForSelector('[data-testid="evaluations-tags"]', { visible: true });
    const tags = await page.$$eval('[data-testid="evaluations-tag"]', (l) =>
      l.map((e) => [e.dataset.tag, e.querySelector('[data-testid="evaluations-tag-counts"]').textContent.trim()]),
    );
    const want = [
      ['Dates', '1 good · 1 bad'],
      ['history', '1 good · 1 bad'],
    ];
    if (JSON.stringify(tags) !== JSON.stringify(want)) throw new Error(`tags ${JSON.stringify(tags)}`);
    await page.click('[data-testid="evaluations-tag"][data-tag="Dates"] summary');
    const models = await page.$$eval('[data-testid="evaluations-tag"][data-tag="Dates"] [data-testid="evaluations-tag-model"]', (l) => l.map((e) => e.dataset.modelId));
    if (JSON.stringify(models) !== '["mock","mock-reasoner"]') throw new Error(`models ${models}`);
    await s.idle();
    await shots(s, SHOTS, 'admin-tags', {
      prepare: async () => {
        await page.waitForSelector('[data-testid="evaluations-tag"][data-tag="Dates"] summary', { visible: true });
        const isOpen = await page.$eval('[data-testid="evaluations-tag"][data-tag="Dates"] details', (d) => d.open);
        if (!isOpen) await page.click('[data-testid="evaluations-tag"][data-tag="Dates"] summary');
      },
    });
    await axe(s, 'tags');
    await noSidewaysScroll(s, 'tags');
  });

  await s.step('EVAL-24: Export downloads every rating as JSON Lines, oldest first', async () => {
    const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'atrium-eval-dl-'));
    const cdp = await page.createCDPSession();
    await cdp.send('Browser.setDownloadBehavior', { behavior: 'allow', downloadPath: dir });
    await page.click('#evaluations-tab-leaderboard');
    await page.waitForSelector('[data-testid="evaluations-export"]', { visible: true });
    await page.click('[data-testid="evaluations-export"]');
    const file = await waitFor(() => fs.readdirSync(dir).find((f) => /^atrium-ratings-\d{4}-\d{2}-\d{2}\.jsonl$/.test(f)), { what: 'the export file' });
    await sleep(300);
    const lines = fs.readFileSync(path.join(dir, file), 'utf8').trim().split('\n').map((l) => JSON.parse(l));
    if (lines.length !== all.length) throw new Error(`${lines.length} lines`);
    if (lines[0].id !== ratings.annWin.id || lines.at(-1).id !== ratings.plain.id) throw new Error('not oldest first');
    if (!lines.every((l) => 'snapshot' in l && 'actualModel' in l)) throw new Error('lines are not RatingDetail');
    await cdp.detach();
    fs.rmSync(dir, { recursive: true, force: true });
  });

  await s.step('EVAL-26: with the ratings feature off the admin still reads the leaderboard and the ratings', async () => {
    await seed.settings('general', { ratingsEnabled: false });
    await s.goto(`${BASE}/leaderboard`, { waitFor: '[data-testid="evaluations-board"]' });
    await waitBoard((r) => r.length === 3, 'the leaderboard while off');
    await s.goto(`${BASE}/ratings`, { waitFor: '[data-testid="evaluations-list"]' });
    await waitRows(all);
    await seed.settings('general', { ratingsEnabled: true });
  });

  await s.step('EVAL-21: after the chat is deleted the rating stays, without its snapshot, and still counts', async () => {
    await seed.call('DELETE', `/api/v1/chats/${d2.chat.id}`, undefined, bob);
    await s.goto(`${BASE}/ratings/${ratings.bobWin.id}`, { waitFor: '[data-testid="evaluations-snapshot"]' });
    const text = await textOf(page, '[data-testid="evaluations-snapshot"]');
    if (!/snapshot is gone/.test(text)) throw new Error(`snapshot ${text}`);
    await s.goto(BASE, { waitFor: '[data-testid="evaluations-board"]' });
    await waitBoard((r) => r.length === 3 && r[2].elo === 983, 'the comparison still counts');
  });

  await s.step('deleting one rating from its page', async () => {
    await s.goto(`${BASE}/ratings/${ratings.bobLoss.id}`, { waitFor: '[data-testid="evaluations-delete"]' });
    await page.click('[data-testid="evaluations-delete"]');
    await page.waitForSelector('[data-testid="confirm-dialog-confirm"]', { visible: true });
    await page.click('[data-testid="confirm-dialog-confirm"]');
    await waitPath(s, /^\/admin\/evaluations\/ratings$/);
    await waitRows(all.filter((id) => id !== ratings.bobLoss.id));
    s.expectHttp(404, new RegExp(`/api/v1/ratings/${ratings.bobLoss.id}$`), 'GET');
    await s.goto(`${BASE}/ratings/${ratings.bobLoss.id}`);
    await waitFor(async () => /This rating is gone/.test((await textOf(page, '[data-testid="evaluations-admin"]')) || ''), { what: 'gone' });
  });

  await s.step("EVAL-23: delete one model's ratings, then every rating: the leaderboard is empty", async () => {
    await s.goto(`${BASE}/ratings`, { waitFor: '[data-testid="evaluations-list"]' });
    await page.click('[data-testid="evaluations-delete-all"]');
    await page.waitForSelector('[data-testid="evaluations-delete-dialog"]', { visible: true });
    await page.select('#evaluations-delete-model', 'mock');
    await page.click('[data-testid="evaluations-delete-confirm"]');
    await page.waitForSelector('[data-testid="evaluations-delete-dialog"]', { hidden: true });
    await waitRows([ratings.annLoss.id, ratings.bobWin.id], 'mock ratings gone');
    await page.click('[data-testid="evaluations-delete-all"]');
    await page.waitForSelector('[data-testid="evaluations-delete-dialog"]', { visible: true });
    await page.select('#evaluations-delete-model', '');
    await page.click('[data-testid="evaluations-delete-confirm"]');
    await page.waitForSelector('[data-testid="evaluations-delete-dialog"]', { hidden: true });
    await waitFor(async () => /No ratings match/.test((await textOf(page, '[data-testid="evaluations-admin"]')) || ''), { what: 'no ratings' });
    await page.click('#evaluations-tab-leaderboard');
    await waitFor(async () => /No models to rank yet/.test((await textOf(page, '[data-testid="evaluations-admin"]')) || ''), { what: 'the empty leaderboard' });
    const left = await seed.call('GET', '/api/v1/ratings');
    if (left.items.length) throw new Error(`${left.items.length} ratings left`);
    await shots(s, SHOTS, 'admin-empty');
  });

  await finish(s);
} catch (err) {
  await finish(s, err);
}
