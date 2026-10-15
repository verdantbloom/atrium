// The screen sweep: every page of Atrium, for an admin, a user and someone signed out, on a server with a little of
// everything in it. Each screen: screenshots at 1440×900 and 390×844 (reports/ar-integrate/screens/), axe (serious
// and critical violations fail the run), no sideways scrolling from 320 to 1440 px, and keyboard focus that can be
// seen (Tab moves into the page and the focused control shows a focus ring).
import path from 'node:path';
import { axe, finish, launch, noSidewaysScroll, seeder, shots, signIn, signOut, sleep, waitFor } from '../lib.mjs';
import { importChat } from '../chat-thread/lib/thread.mjs';
import { seedFile, useMockEmbeddings, waitReady } from '../knowledge/helpers.js';
import { REPO } from './lib/journey.js';

const base = process.argv[2];
const SCREENS = process.env.ATRIUM_SHOTS || path.join(REPO, 'reports/ar-integrate/screens');
const s = await launch(base, { tag: 'journey:screens', out: SCREENS });
const { page } = s;

/** Wait until the page has settled: no skeletons or busy markers, no request in flight. */
async function settled() {
  await waitFor(() => page.evaluate(() => !document.querySelector('.ui-skeleton, [aria-busy="true"]')), { what: 'no skeleton', timeout: 20000 }).catch(() => {});
  await s.idle(400);
}

/** Tab into the page: the focused element is a real control and shows a visible focus indicator. */
async function focusVisible(label) {
  await page.evaluate(() => {
    document.activeElement?.blur?.();
    window.scrollTo(0, 0);
  });
  for (let i = 0; i < 3; i++) await page.keyboard.press('Tab');
  const r = await page.evaluate(() => {
    const el = document.activeElement;
    if (!el || el === document.body) return { ok: false, what: 'nothing focused' };
    const st = getComputedStyle(el);
    const ring = (st.outlineStyle !== 'none' && parseFloat(st.outlineWidth) > 0) || (st.boxShadow && st.boxShadow !== 'none');
    return { ok: ring, what: `${el.tagName.toLowerCase()}${el.id ? `#${el.id}` : ''}.${[...el.classList].join('.')} outline=${st.outlineStyle} ${st.outlineWidth} shadow=${st.boxShadow}` };
  });
  if (!r.ok) s.problems.push({ step: label, what: `focus not visible: ${r.what}` });
}

/** One screen: open it, wait, shots, axe, sideways scrolling, focus. */
async function screen(name, url, { ready, prepare } = {}) {
  await s.step(`screen ${name}`, async () => {
    const open = async () => {
      await s.goto(url, ready ? { waitFor: ready } : {});
      await settled();
      if (prepare) await prepare();
    };
    await open();
    await shots(s, SCREENS, name, {
      prepare: async () => {
        await settled();
        if (prepare) await prepare();
      },
    });
    await open();
    await axe(s, name);
    await noSidewaysScroll(s, name, [320, 390, 768, 1024, 1440]);
    await focusVisible(name);
  });
}

const ids = {};
try {
  const seed = await seeder(base);
  await seed.shareModels(['mock', 'mock-reasoner', 'mock-tools']);
  await useMockEmbeddings(seed);
  const USER = await seed.user({ name: 'Uma User' });
  await seed.settings('tasks', { followUpsEnabled: false });

  await s.step('seed a little of everything', async () => {
    ids.chat = (await seed.chat({ title: 'Lighthouse questions', message: 'What makes a lighthouse visible at night?' })).id;
    ids.rich = await importChat(seed, undefined, {
      title: 'Formatting showcase',
      turns: [['Show me some formatting', '## Heading\n\nSome **bold** text, a list:\n\n- one\n- two\n\n```python\nprint("hi")\n```\n\nMath: $E = mc^2$.\n\n| a | b |\n|---|---|\n| 1 | 2 |']],
    });
    ids.note = (await seed.note({ title: 'Harbour plan', content: '# Harbour plan\n\nStalls along the quay.' })).id;
    const kb = await seed.call('POST', '/api/v1/knowledge-bases', { name: 'Handbook', description: 'How things work', access: { everyone: 'read', grants: [] } });
    ids.kb = kb.id;
    await seedFile(seed, kb.id, 'lamp.md', '# The lamp\n\nThe lamp is an LED lantern.\n');
    await waitReady(seed, kb.id);
    ids.model = (await seed.call('POST', '/api/v1/models', { id: 'helper', kind: 'custom', name: 'Helper', baseModelId: 'mock', access: { everyone: 'read', grants: [] } })).id;
    ids.prompt = (await seed.prompt({ command: 'summary', name: 'Summary', content: 'Summarise: {{CLIPBOARD}}' })).id;
    ids.skill = (await seed.call('POST', '/api/v1/skills', { slug: 'cite-sources', name: 'Cite sources', description: 'How we cite papers.', instructions: 'Number every source.' })).id;
    ids.channel = (await seed.call('POST', '/api/v1/channels', { name: 'harbour', description: 'Harbour news' })).id;
    await seed.call('POST', `/api/v1/channels/${ids.channel}/messages`, { content: 'Welcome to #harbour!' });
    ids.automation = (
      await seed.call('POST', '/api/v1/automations', { name: 'Tide report', prompt: 'Write the tide report', modelId: 'mock', schedule: { kind: 'rrule', rrule: 'FREQ=DAILY', start: '2026-10-14T07:00' }, timezone: 'UTC' })
    ).id;
    const cals = (await seed.call('GET', '/api/v1/calendars')).items;
    const start = new Date(Math.ceil(Date.now() / 3600000) * 3600000 + 3600000);
    await seed.call('POST', `/api/v1/calendars/${cals[0].id}/events`, { title: 'Harbour walk', start: start.toISOString(), end: new Date(start.getTime() + 3600000).toISOString(), timezone: 'UTC', reminders: [10] });
    ids.share = (await seed.call('POST', `/api/v1/chats/${ids.chat}/share`, { audience: 'public' })).token;
  });

  // Signed out.
  await screen('auth', '/auth', { ready: '#email' });
  await screen('licences', '/licences', { ready: '[data-testid="licences-npm"]' });
  await screen('shared-chat', `/s/${ids.share}`, { ready: '[data-testid="share-message-assistant"]' });

  await s.step('sign in as the admin', () => signIn(s));
  const admin = [
    ['chat-new', '/', '#composer-input'],
    ['chat-thread', `/c/${ids.chat}`, '[data-testid="message-assistant"]'],
    ['chat-formatting', `/c/${ids.rich}`, '[data-testid="message-assistant"] .katex'],
    ['archived', '/archived'],
    ['notes', '/notes', '[data-testid="notes-page"]'],
    ['note-editor', `/notes/${ids.note}`, '.cm-editor'],
    ['images', '/images'],
    ['channels', '/channels'],
    ['channel', `/channels/${ids.channel}`, '[data-testid="channels-title"]'],
    ['calendar', '/calendar', '[data-testid="calendar-view"]'],
    ['automations', '/automations', '[data-testid="automations-new"]'],
    ['automation', `/automations/${ids.automation}`, '[data-testid="automation-detail"]'],
    ['notifications', '/notifications'],
    ['workspace', '/workspace'],
    ['workspace-models', '/workspace/models'],
    ['workspace-model-editor', `/workspace/models/edit/${ids.model}`],
    ['workspace-model-new', '/workspace/models/new'],
    ['workspace-knowledge', '/workspace/knowledge', '[data-testid="knowledge-list-page"]'],
    ['workspace-knowledge-base', `/workspace/knowledge/${ids.kb}`, '[data-testid="knowledge-file"]'],
    ['workspace-prompts', '/workspace/prompts'],
    ['workspace-prompt', `/workspace/prompts/${ids.prompt}`],
    ['workspace-prompt-new', '/workspace/prompts/new'],
    ['workspace-tools', '/workspace/tools'],
    ['workspace-tool-new', '/workspace/tools/new'],
    ['workspace-skills', '/workspace/skills'],
    ['workspace-skill', `/workspace/skills/${ids.skill}`],
    ['workspace-skill-new', '/workspace/skills/new'],
    ...['account', 'general', 'prompt', 'personalization', 'voice', 'notifications', 'chats', 'shared', 'usage', 'about'].map((t) => [`settings-${t}`, `/settings/${t}`]),
    ...['users', 'groups', 'provisioning', 'connections', 'models', 'evaluations', 'automations', 'usage'].map((t) => [`admin-${t}`, `/admin/${t}`]),
    ...['general', 'auth', 'interface', 'banners', 'documents', 'files', 'web', 'audio', 'images', 'code', 'tools', 'webhooks', 'usage', 'backup', 'audit'].map((sec) => [
      `admin-settings-${sec}`,
      sec === 'general' ? '/admin/settings' : `/admin/settings?section=${sec}`,
      `[data-testid="as-panel-${sec}"]`,
    ]),
    ['dev-kit', '/dev/kit', '[data-testid="library-smoke"]'],
    ['not-found', '/no/such/page'],
  ];
  for (const [name, url, ready] of admin) await screen(name, url, { ready });

  await s.step('sign in as a user', async () => {
    await signOut(s);
    await signIn(s, USER);
  });
  const user = [
    ['user-chat-new', '/', '#composer-input'],
    ['user-workspace', '/workspace'],
    ['user-workspace-models', '/workspace/models'],
    ['user-workspace-knowledge', '/workspace/knowledge', '[data-testid="knowledge-list-page"]'],
    ['user-settings-general', '/settings/general'],
    ['user-admin-forbidden', '/admin/users'],
  ];
  for (const [name, url, ready] of user) await screen(name, url, { ready });

  await sleep(100);
  await finish(s);
} catch (err) {
  await finish(s, err);
}
