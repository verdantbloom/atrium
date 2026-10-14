// Skills e2e (2/2), people other than the admin (atrium-server spec/features/skills.md rules 3–4, permissions.md §4):
// the owner shares a skill in its sharing panel (a group can use it, a person can edit it); a group member reads it
// and its files but can't change it, and after leaving the group gets "not found" (SKILL-20); the person with edit
// access changes it but can't share or delete it; without `workspace.skills` there is no way to create (SKILL-2), and
// import needs both keys (SKILL-16, SKILL-25).
//
//   node e2e/skills/2-people.mjs http://127.0.0.1:22446
import { axe, finish, launch, noSidewaysScroll, seeder, shots, signIn, signOut, sleep, waitFor } from '../lib.mjs';

const SHOTS = process.env.ATRIUM_SHOTS || new URL('../../reports/ar-workspace', import.meta.url).pathname;
const FAILS = new URL('../../build/e2e-fail/skills', import.meta.url).pathname;
const s = await launch(process.argv[2], { tag: 'skills-people', out: FAILS });
const { page } = s;
const text = () => page.evaluate(() => document.body.innerText);
const expectText = (re, timeout = 15000) => waitFor(async () => re.test(await text()), { timeout, what: `text ${re}` });
const toast = (re) => waitFor(async () => (await page.$$eval('[data-testid="toast"], .ui-toast', (els) => els.map((e) => e.innerText))).some((t) => re.test(t)), { what: `toast ${re}` });
const rows = () => page.$$eval('[data-testid="skills-row"]', (els) => els.map((e) => e.dataset.slug));

async function openList() {
  await s.goto('/workspace/skills', { waitFor: '[data-testid="skills-page"]' });
  await waitFor(async () => !(await page.$('[data-testid="skills-page"] .ui-skeleton')), { what: 'list loaded' });
  await s.idle();
}

let err;
try {
  const seed = await seeder(s.BASE);
  const mia = await seed.user({ name: 'Mia Member' });
  const ed = await seed.user({ name: 'Ed Editor' });
  const ivy = await seed.user({ name: 'Ivy Importer' });
  const me = await seed.call('GET', '/api/v1/me');
  const support = await seed.group({ name: 'Support', memberIds: [mia.id, me.id] });
  // Ivy may import, but not create: import needs both (SKILL-25)
  await seed.group({ name: 'Importers', memberIds: [ivy.id], permissions: { 'workspace.skills_import': true } });
  const skill = await seed.call('POST', '/api/v1/skills', {
    slug: 'triage',
    name: 'Triage',
    description: 'Use when sorting incoming support tickets.',
    instructions: '# Triage\n\nSort by **urgency**, then by customer tier.',
  });
  const part = new FormData();
  part.append('file', new Blob(['Hello {{name}},'], { type: 'text/markdown' }), 'reply.md');
  const tpl = await fetch(`${s.BASE}/api/v1/skills/${skill.id}/files/${encodeURIComponent('templates/reply.md')}`, {
    method: 'PUT',
    headers: { Authorization: `Bearer ${seed.token}` },
    body: part,
  });
  if (!tpl.ok) throw new Error(`file put: ${tpl.status} ${await tpl.text()}`);

  await s.step('the owner shares the skill: the group can use it, a person can edit it', async () => {
    await signIn(s);
    await s.goto(`/workspace/skills/${skill.id}`, { waitFor: '[data-testid="skill-access"]' });
    await s.idle();
    await waitFor(() => page.$$eval('#skill-access-group option', (o) => o.some((x) => x.textContent === 'Support')), { what: 'groups listed' });
    const value = await page.$$eval('#skill-access-group option', (o) => o.find((x) => x.textContent === 'Support').value);
    await page.select('#skill-access-group', value);
    await page.type('#skill-access-person', 'Ed E');
    await page.waitForSelector('.skills-access-result', { visible: true });
    await page.click('.skills-access-result');
    await waitFor(() => page.$$eval('[data-testid="skill-access-grant"]', (els) => els.length === 2), { what: 'two grants' });
    const edRow = await waitFor(async () => {
      for (const h of await page.$$('[data-testid="skill-access-grant"]')) if ((await h.evaluate((e) => e.innerText)).includes('Ed Editor')) return h;
      return null;
    });
    await (await edRow.$('select')).select('write');
    await page.click('[data-testid="skill-access-save"]');
    await waitFor(async () => (await seed.call('GET', `/api/v1/skills/${skill.id}`)).access.grants.length === 2, { what: 'grants stored' });
    const a = (await seed.call('GET', `/api/v1/skills/${skill.id}`)).access;
    const got = a.grants.map((g) => `${g.principalType}:${g.principalId}:${g.level}`).sort().join();
    if (got !== [`group:${support.id}:read`, `user:${ed.id}:write`].sort().join() || a.everyone !== 'none') throw new Error(`access ${JSON.stringify(a)}`);
    await shots(s, SHOTS, 'skills-sharing', { prepare: () => page.$eval('[data-testid="skill-access"]', (e) => e.scrollIntoView({ block: 'center' })) });
    await signOut(s);
  });

  await s.step('SKILL-2 / SKILL-20 a group member reads it and its files; no changes; no way to create', async () => {
    await signIn(s, mia);
    await openList();
    await waitFor(async () => JSON.stringify(await rows()) === '["triage"]', { what: 'the shared skill' });
    if (await page.$('[data-testid="skills-new"]')) throw new Error('"New skill" without workspace.skills');
    if (await page.$('[data-testid="skills-import-open"]')) throw new Error('import without the import permission');
    if (await page.$('[data-testid="skills-row"] button[role="switch"]')) throw new Error('a reader can turn it off');
    await s.goto(`/workspace/skills/${skill.id}`, { waitFor: '[data-testid="skill-page"]' });
    await s.idle();
    await expectText(/This skill is shared with you to use and read/);
    await page.waitForSelector('[data-testid="skill-instructions"] strong', { visible: true });
    for (const t of ['skill-edit', 'skill-delete', 'skill-access', 'skill-add-file', 'skill-file-delete']) {
      if (await page.$(`[data-testid="${t}"]`)) throw new Error(`${t} offered to a reader`);
    }
    const href = await page.$eval('[data-testid="skill-file"][data-path="templates/reply.md"] a', (a) => a.getAttribute('href'));
    const r = await fetch(new URL(href, s.BASE), { headers: { Authorization: `Bearer ${await seed.tokenOf(mia)}` } });
    if ((await r.text()) !== 'Hello {{name}},') throw new Error('a reader cannot download the file');
    const patch = await seed.call('PATCH', `/api/v1/skills/${skill.id}`, { description: 'x' }, mia).then(() => null, (e) => e.status);
    if (patch !== 403) throw new Error(`a reader's PATCH: ${patch ?? 'accepted'}`);
    await shots(s, SHOTS, 'skills-reader', { prepare: () => page.waitForSelector('[data-testid="skill-instructions"]', { visible: true }) });
    await axe(s, 'reader');
    await noSidewaysScroll(s, 'reader');
    await s.goto('/workspace/skills/new', { waitFor: '#main' });
    await expectText(/You can't create skills/);
  });

  await s.step('SKILL-20 after leaving the group the skill is gone ("not found")', async () => {
    await seed.call('DELETE', `/api/v1/groups/${support.id}/members/${mia.id}`);
    s.expectHttp(404, new RegExp(`^/api/v1/skills/${skill.id}$`), 'GET');
    await s.goto(`/workspace/skills/${skill.id}`, { waitFor: '#main' });
    await expectText(/Skill not found/);
    await openList();
    await expectText(/No skills yet|Skills others share with you show up here/);
    await signOut(s);
  });

  await s.step('a person with edit access changes it, but can neither share nor delete it', async () => {
    await signIn(s, ed);
    await s.goto(`/workspace/skills/${skill.id}`, { waitFor: '[data-testid="skill-edit"]' });
    await s.idle();
    if (await page.$('[data-testid="skill-delete"]')) throw new Error('a writer may delete');
    if (await page.$('[data-testid="skill-access-save"]')) throw new Error('a writer may share');
    if (await page.$('[data-testid="skill-export"]')) throw new Error('export offered without workspace.skills_export');
    await page.click('[data-testid="skill-edit"]');
    await page.waitForSelector('#skill-description', { visible: true });
    await s.idle();
    await page.$eval('#skill-description', (e) => e.select());
    await page.type('#skill-description', 'Use when sorting tickets by urgency.');
    await page.$eval('[data-testid="skill-save"]', (b) => b.click());
    await toast(/Saved/);
    if ((await seed.call('GET', `/api/v1/skills/${skill.id}`)).description !== 'Use when sorting tickets by urgency.') throw new Error('not saved');
    const share = await seed.call('PATCH', `/api/v1/skills/${skill.id}`, { access: { everyone: 'read', grants: [] } }, ed).then(() => null, (e) => e.status);
    if (share !== 403) throw new Error(`a writer's access change: ${share ?? 'accepted'}`);
    await signOut(s);
  });

  await s.step('SKILL-25 / SKILL-16 importing needs workspace.skills as well; exporting needs its key', async () => {
    await signIn(s, ivy);
    await openList();
    if (await page.$('[data-testid="skills-import-open"]')) throw new Error('import offered without workspace.skills');
    const form = new FormData();
    form.append('file', new Blob([Buffer.from('PK')], { type: 'application/zip' }), 'x.zip');
    const r = await fetch(`${s.BASE}/api/v1/skills/import`, { method: 'POST', headers: { Authorization: `Bearer ${await seed.tokenOf(ivy)}` }, body: form });
    const body = await r.json();
    if (r.status !== 403 || body.code !== 'permission_denied') throw new Error(`import without workspace.skills: ${r.status} ${body.code}`);
    // the owner without the export key: no export link (admins hold every key, so ask the server as Ed)
    const exp = await fetch(`${s.BASE}/api/v1/skills/${skill.id}/export`, { headers: { Authorization: `Bearer ${await seed.tokenOf(ed)}` } });
    if (exp.status !== 403) throw new Error(`export without the key: ${exp.status}`);
    await sleep(100);
    await signOut(s);
  });
} catch (e) {
  err = e;
}
await finish(s, err);
