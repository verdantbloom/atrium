// Automations on their own: a one-time automation made in the editor runs when due (picked up by the scheduler),
// into a new chat in the chosen project; the open page follows it live; afterwards it has no next run.
// Criteria: AUTO-16 (new chat each run, in the project, titled "<name> · <date>"), AUTO-18, AUTO-31.
import { launch, signIn, shots, axe, finish, seeder, waitFor, waitPath } from '../lib.mjs';
import { SHOTS, fill, choose, localIn, automations, runRowStatuses } from './helpers.mjs';

const s = await launch(process.argv[2], { tag: 'automations-scheduled', out: SHOTS });
const { page } = s;
const TZ = 'Europe/Berlin';

try {
  const seed = await seeder(s.BASE);
  await seed.shareModels();
  const eve = await seed.user({ name: 'Eve Planner' });
  const project = await seed.project({ name: 'Reports' }, eve);
  await signIn(s, eve);

  await s.step('make a one-time automation for the next minutes, into a new chat in a project', async () => {
    await s.goto('/automations/new', { waitFor: '#automation-name' });
    await fill(s, '#automation-name', 'Friday reminder');
    await fill(s, '#automation-prompt', 'Remind {{USER_NAME}} to send the report.');
    await choose(s, '#automation-kind', 'Once');
    await choose(s, '#automation-timezone', TZ);
    // At least a minute ahead when saved: the next whole minute after 75 seconds from now.
    const at = localIn(Date.now() + 75000 + 60000, TZ);
    s.at = at;
    await fill(s, '#automation-at', at);
    await page.waitForSelector('#automation-project', { visible: true });
    await choose(s, '#automation-project', project.id);
    await choose(s, '#automation-target', 'new_chat_each_run');
    await waitFor(async () => (await page.$$('.automations-preview-list li')).length === 1, { what: 'preview' });
    await s.navigating(() => page.click('[data-testid="automation-save"]'));
    await waitPath(s, /^\/automations\/[0-9a-f-]{36}$/);
    const [a] = await automations(seed, eve);
    if (a.schedule.kind !== 'once' || localIn(Date.parse(a.schedule.at), TZ) !== at || a.target.projectId !== project.id || a.target.mode !== 'new_chat_each_run') {
      throw new Error(JSON.stringify(a));
    }
    s.a = a;
    const text = await page.$eval('.automations-facts', (e) => e.textContent);
    if (!/A new chat for each run · in Reports/.test(text)) throw new Error(text);
    await page.waitForSelector('[data-testid="automation-runs-empty"]', { visible: true });
  });

  await s.step('AUTO-18 when due, the scheduler runs it within 30 s; the open page shows the run as it happens', async () => {
    const due = Date.parse(s.a.schedule.at);
    const row = await waitFor(async () => (await runRowStatuses(s))[0], { what: 'scheduled run row', timeout: due - Date.now() + 45000, interval: 500 });
    if (!row) throw new Error('no row');
    const [r] = (await seed.call('GET', `/api/v1/automations/${s.a.id}/runs`, undefined, eve)).items;
    if (r.trigger !== 'schedule' || r.scheduledFor !== s.a.schedule.at) throw new Error(JSON.stringify(r));
    if (Date.parse(r.createdAt) - due > 30000) throw new Error(`picked up ${(Date.parse(r.createdAt) - due) / 1000} s late`);
    await waitFor(async () => (await runRowStatuses(s))[0] === 'succeeded', { what: 'succeeded', timeout: 60000 });
    const text = await page.$eval('[data-testid="automation-run-row"]', (e) => e.textContent);
    if (!/Scheduled/.test(text)) throw new Error(text);
  });

  await s.step('AUTO-31 after its run a one-time automation has no next run and does not run again', async () => {
    await waitFor(async () => (await page.$eval('[data-testid="automation-state"]', (e) => e.textContent)) === 'Finished', { what: 'finished' });
    const next = await page.$eval('[data-testid="automation-next"]', (e) => e.textContent);
    if (next !== 'No further run') throw new Error(next);
    const [a] = await automations(seed, eve);
    if (a.nextRunAt !== null || a.lastRunStatus !== 'succeeded') throw new Error(JSON.stringify(a));
    await shots(s, SHOTS, 'automations-detail-finished');
    await axe(s, 'finished');
  });

  await s.step('AUTO-16 the run wrote a new chat in the project, titled with the name and the date', async () => {
    const [r] = (await seed.call('GET', `/api/v1/automations/${s.a.id}/runs`, undefined, eve)).items;
    const chat = await seed.call('GET', `/api/v1/chats/${r.chatId}`, undefined, eve);
    if (chat.projectId !== project.id || chat.title !== `Friday reminder · ${s.at.slice(0, 10)}`) throw new Error(JSON.stringify({ p: chat.projectId, t: chat.title }));
    await s.navigating(() => page.click('[data-testid="automation-run-chat"]'));
    await waitPath(s, new RegExp(`^/c/${r.chatId}$`));
    const user = await page.waitForSelector('[data-testid="message-user-text"]', { visible: true }).then((h) => h.evaluate((e) => e.textContent.trim()));
    if (user !== 'Remind Eve Planner to send the report.') throw new Error(user);
  });

  await s.step('the list shows it finished, with its last run', async () => {
    await s.goto('/automations', { waitFor: '[data-testid="automation-row"]' });
    const row = await page.$eval('[data-testid="automation-row"]', (e) => e.textContent);
    if (!/Finished/.test(row) || !/No further run/.test(row) || !/last run succeeded/.test(row)) throw new Error(row);
  });

  await finish(s);
} catch (err) {
  await finish(s, err);
}
