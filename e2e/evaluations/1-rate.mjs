// evaluations e2e (1/3): rating replies in a chat (spec features/evaluations.md). Thumbs up rates at once and opens
// the details (EVAL-1), reasons that fit the value, tags and a comment (EVAL-4, EVAL-6), switching and removing
// (EVAL-7), the limits checked before sending (EVAL-5), a rating made elsewhere or deleted by an admin reaching the
// open chat (EVAL-25), the rating kept after a reload, keyboard use, and the thumbs hidden without `chat.rate` or with
// the `ratings` feature off (EVAL-2).
//
//   scripts/backend.sh 22580 start && node e2e/evaluations/1-rate.mjs http://127.0.0.1:22580
import { axe, finish, launch, noSidewaysScroll, seeder, shots, signIn, sleep, waitFor } from '../lib.mjs';
import { SHOTS, clickIn, pressed, ratingOf, reply, sel, textOf, waitPressed } from './lib/eval.mjs';

const s = await launch(process.argv[2], { tag: 'evaluations:rate', out: SHOTS });
const { page } = s;
const puts = [];
page.on('response', (r) => {
  if (r.request().method() === 'PUT' && /\/rating$/.test(new URL(r.url()).pathname)) puts.push(r.status());
});

try {
  const seed = await seeder(s.BASE);
  await seed.shareModels(['mock', 'mock-reasoner', 'mock-tools']);
  await seed.settings('tasks', { tagsEnabled: false, followUpsEnabled: false });
  const ann = await seed.user({ name: 'Ann Rater' });
  const chat = await seed.chat({ title: 'Lighthouses', message: 'How do lighthouses keep their lamps turning?' }, ann);
  const answer = chat.activeLeafId;
  const open = async () => {
    await s.goto(`/c/${chat.id}`, { waitFor: reply(answer) });
    await s.idle();
  };

  await s.step('a finished reply has thumbs up and down, not pressed', async () => {
    await signIn(s, ann);
    await open();
    await page.hover(reply(answer));
    await page.waitForSelector(`${reply(answer)} ${sel.up}`, { visible: true });
    if ((await pressed(page, answer, 'up')) !== 'false' || (await pressed(page, answer, 'down')) !== 'false') throw new Error('a thumb is pressed before rating');
    const label = await page.$eval(`${reply(answer)} [data-testid="evaluations-rate"]`, (e) => e.getAttribute('aria-label'));
    if (label !== 'Rate this reply') throw new Error(`group label ${label}`);
    // The question has no thumbs.
    if (await page.$('[data-testid="message-user"] [data-testid="evaluations-up"]')) throw new Error('thumbs on a question');
  });

  await s.step('EVAL-1: thumbs up rates at once (201) and opens the details', async () => {
    await clickIn(page, answer, 'evaluations-up');
    await page.waitForSelector(sel.dialog, { visible: true });
    const r = await waitFor(() => ratingOf(seed, chat.id, answer, ann), { what: 'the stored rating' });
    if (r.value !== 1 || r.reasons.length || r.tags.length || r.comment !== null) throw new Error(`stored ${JSON.stringify(r)}`);
    if (r.modelId !== 'mock') throw new Error(`modelId ${r.modelId}`);
    if (puts[0] !== 201) throw new Error(`first PUT answered ${puts[0]}`);
    await waitPressed(page, answer, 'up', 'true');
    const reasons = await page.$$eval('[data-testid="evaluations-reasons"] button', (l) => l.map((b) => b.textContent.trim()));
    if (!reasons.includes('Helpful') || reasons.includes('Too long')) throw new Error(`reasons for a thumbs up: ${reasons}`);
    await s.idle();
    await shots(s, SHOTS, 'rate-dialog', {
      prepare: async () => {
        // The phone size reloads the page: open the details again.
        if (!(await page.$(sel.dialog))) {
          await page.waitForSelector(reply(answer), { visible: true });
          await clickIn(page, answer, 'evaluations-up');
          await page.waitForSelector(sel.dialog, { visible: true });
        }
        await sleep(200);
      },
    });
    await axe(s, 'rate dialog');
  });

  await s.step('EVAL-4/EVAL-6: thumbs down with "Too long" and "Other", tags and a comment', async () => {
    if (!(await page.$(sel.dialog))) {
      await clickIn(page, answer, 'evaluations-up');
      await page.waitForSelector(sel.dialog, { visible: true });
    }
    await page.click('[data-testid="evaluations-value-down"]');
    await page.waitForSelector('[data-testid="evaluations-reason-too_long"]', { visible: true });
    if (await page.$('[data-testid="evaluations-reason-helpful"]')) throw new Error('positive reasons offered with a thumbs down');
    await page.click('[data-testid="evaluations-reason-too_long"]');
    await page.click('[data-testid="evaluations-reason-other"]');
    await page.type('#evaluations-tags', ' dates, Dates ,maths');
    await page.type('#evaluations-comment', 'The second paragraph repeats the first.');
    await page.click(sel.save);
    await page.waitForSelector(sel.dialog, { hidden: true });
    const r = await ratingOf(seed, chat.id, answer, ann);
    if (r.value !== -1) throw new Error(`value ${r.value}`);
    if (JSON.stringify(r.reasons) !== '["too_long","other"]') throw new Error(`reasons ${r.reasons}`);
    if (JSON.stringify(r.tags) !== '["dates","maths"]') throw new Error(`tags ${r.tags}`);
    if (r.comment !== 'The second paragraph repeats the first.') throw new Error(`comment ${r.comment}`);
    if (puts.at(-1) !== 200) throw new Error(`replacing answered ${puts.at(-1)}`);
    await waitPressed(page, answer, 'down', 'true');
    await waitPressed(page, answer, 'up', 'false');
  });

  await s.step('switching to a thumbs up keeps tags and comment and drops "Too long"', async () => {
    await clickIn(page, answer, 'evaluations-up');
    await page.waitForSelector(sel.dialog, { visible: true });
    const r = await waitFor(async () => {
      const x = await ratingOf(seed, chat.id, answer, ann);
      return x?.value === 1 ? x : null;
    }, { what: 'the switched rating' });
    if (JSON.stringify(r.reasons) !== '["other"]') throw new Error(`reasons ${r.reasons}`);
    if (JSON.stringify(r.tags) !== '["dates","maths"]' || r.comment !== 'The second paragraph repeats the first.') throw new Error(`lost details ${JSON.stringify(r)}`);
    const pressedReasons = await page.$$eval('[data-testid="evaluations-reasons"] button[aria-pressed="true"]', (l) => l.map((b) => b.dataset.testid));
    if (JSON.stringify(pressedReasons) !== '["evaluations-reason-other"]') throw new Error(`pressed reasons in the dialog ${pressedReasons}`);
    if ((await page.$eval('#evaluations-tags', (e) => e.value)) !== 'dates, maths') throw new Error('tags not shown');
  });

  await s.step('EVAL-5: more than 10 tags or 2000 characters are refused before sending', async () => {
    const before = puts.length;
    await page.click('#evaluations-tags', { clickCount: 3 });
    await page.keyboard.press('Backspace');
    await page.type('#evaluations-tags', Array.from({ length: 11 }, (_, i) => `t${i}`).join(','));
    await waitFor(async () => /At most 10 tags/.test((await textOf(page, sel.dialog)) || ''), { what: 'the tags error' });
    if (!(await page.$eval(sel.save, (b) => b.disabled))) throw new Error('Save is enabled with 11 tags');
    await page.click('#evaluations-tags', { clickCount: 3 });
    await page.keyboard.press('Backspace');
    await page.$eval('#evaluations-comment', (e) => e.select());
    await page.keyboard.press('Backspace');
    await page.evaluate(() => navigator.clipboard?.writeText?.('')).catch(() => {});
    // 2001 characters: type a long text quickly through the native setter, then one key so React sees it.
    await page.$eval('#evaluations-comment', (e) => {
      const set = Object.getOwnPropertyDescriptor(HTMLTextAreaElement.prototype, 'value').set;
      set.call(e, 'x'.repeat(2000));
      e.dispatchEvent(new Event('input', { bubbles: true }));
    });
    await page.type('#evaluations-comment', 'y');
    await waitFor(async () => /At most 2000 characters/.test((await textOf(page, sel.dialog)) || ''), { what: 'the comment error' });
    if (!(await page.$eval(sel.save, (b) => b.disabled))) throw new Error('Save is enabled with 2001 characters');
    if (puts.length !== before) throw new Error('something was sent');
    await page.keyboard.press('Escape');
    await page.waitForSelector(sel.dialog, { hidden: true });
  });

  await s.step('EVAL-7: Remove rating deletes it; the thumbs go back', async () => {
    await clickIn(page, answer, 'evaluations-up');
    await page.waitForSelector(sel.dialog, { visible: true });
    await page.click(sel.remove);
    await page.waitForSelector(sel.dialog, { hidden: true });
    await waitPressed(page, answer, 'up', 'false');
    if ((await ratingOf(seed, chat.id, answer, ann)) !== null) throw new Error('the rating is still stored');
  });

  await s.step('EVAL-25: a rating set elsewhere, then deleted by an admin, shows here live', async () => {
    const r = await seed.call('PUT', `/api/v1/chats/${chat.id}/messages/${answer}/rating`, { value: -1, reasons: ['inaccurate'] }, ann);
    await s.frame((f) => f.dir === 'in' && f.event === 'rating.changed' && f.data?.messageId === answer && f.data?.value === -1, { what: 'rating.changed (-1)' });
    await page.hover(reply(answer));
    await waitPressed(page, answer, 'down', 'true', 'the thumbs down from the other tab');
    await seed.call('DELETE', `/api/v1/ratings/${r.id}`);
    await s.frame((f) => f.dir === 'in' && f.event === 'rating.changed' && f.data?.messageId === answer && f.data?.value === null, { what: 'rating.changed (null)' });
    await waitPressed(page, answer, 'down', 'false', 'deleted by the admin');
  });

  await s.step('keyboard: Tab reaches the thumbs, Enter rates, Escape closes the details', async () => {
    await page.focus(`${reply(answer)} [data-testid="message-copy"], ${reply(answer)} button`);
    let found = false;
    for (let i = 0; i < 12 && !found; i++) {
      found = await page.evaluate(() => document.activeElement?.dataset?.testid === 'evaluations-down');
      if (!found) await page.keyboard.press('Tab');
    }
    if (!found) throw new Error('Tab never reached the thumbs down');
    const ring = await page.evaluate(() => {
      const st = getComputedStyle(document.activeElement);
      return st.outlineStyle !== 'none' || st.boxShadow !== 'none';
    });
    if (!ring) throw new Error('no visible focus on the thumb');
    await page.keyboard.press('Enter');
    await page.waitForSelector(sel.dialog, { visible: true });
    const inside = await page.evaluate(() => !!document.activeElement?.closest('[data-testid="evaluations-dialog"]'));
    if (!inside) throw new Error('focus did not move into the dialog');
    await page.keyboard.press('Escape');
    await page.waitForSelector(sel.dialog, { hidden: true });
    const back = await page.evaluate(() => document.activeElement?.dataset?.testid);
    if (back !== 'evaluations-down') throw new Error(`focus went back to ${back}`);
    if ((await ratingOf(seed, chat.id, answer, ann))?.value !== -1) throw new Error('Enter did not rate');
  });

  await s.step('the rating is still shown after a reload', async () => {
    await open();
    await page.hover(reply(answer));
    await waitPressed(page, answer, 'down', 'true');
    await page.mouse.move(5, 5);
    await shots(s, SHOTS, 'rated-reply', {
      prepare: async () => {
        await page.waitForSelector(reply(answer), { visible: true });
        await page.hover(reply(answer));
        await sleep(150);
      },
    });
    await axe(s, 'rated reply');
    await noSidewaysScroll(s, 'rated reply');
  });

  await s.step('EVAL-2: without chat.rate the rated reply keeps only its thumb (to remove it); others have none', async () => {
    const second = await seed.send(chat.id, 'And in fog?', {}, ann);
    const other = second.run.messageIds[0];
    await seed.call('PATCH', '/api/v1/permissions/defaults', { permissions: { 'chat.rate': false } });
    await open();
    await page.waitForSelector(reply(other), { visible: true });
    await page.hover(reply(answer));
    await waitPressed(page, answer, 'down', 'true');
    if (await page.$(`${reply(answer)} ${sel.up}`)) throw new Error('thumbs up offered without chat.rate');
    if (await page.$(`${reply(other)} ${sel.up}`)) throw new Error('an unrated reply offers rating without chat.rate');
    await clickIn(page, answer, 'evaluations-down');
    await page.waitForSelector(sel.dialog, { visible: true });
    if (await page.$(sel.save)) throw new Error('Save offered without chat.rate');
    await page.click(sel.remove);
    await page.waitForSelector(sel.dialog, { hidden: true });
    await waitFor(async () => !(await page.$(`${reply(answer)} ${sel.down}`)), { what: 'the thumb gone' });
    if ((await ratingOf(seed, chat.id, answer, ann)) !== null) throw new Error('not removed');
    await seed.call('PATCH', '/api/v1/permissions/defaults', { permissions: { 'chat.rate': null } });
  });

  await s.step('EVAL-2: with the ratings feature off there are no thumbs', async () => {
    await seed.settings('general', { ratingsEnabled: false });
    await open();
    await page.hover(reply(answer));
    await sleep(300);
    if (await page.$(`${reply(answer)} [data-testid="evaluations-rate"]`)) throw new Error('thumbs while the feature is off');
    await seed.settings('general', { ratingsEnabled: true });
    await open();
    await page.hover(reply(answer));
    await page.waitForSelector(`${reply(answer)} ${sel.up}`, { visible: true });
  });

  await finish(s);
} catch (err) {
  await finish(s, err);
}
