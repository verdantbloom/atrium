// settings-account e2e, part 3: what the settings show when the admin takes rights away (permissions.md §3).
//   - AUTH-25: without `settings.interface` the General tab says so and its controls are disabled; /me/settings
//     returns null for every typed field
//   - AUTH-26: without `chat.system_prompt` the System prompt tab says so (no form)
//   - without `chat.export`, `chat.import`, `chat.delete` those chat actions are disabled with the reason
//   - AUTH-28: API keys off on the server: a notice and no create button; an admin keeps every right
//
//   node e2e/settings-account/3-restricted.mjs http://127.0.0.1:22450
import { axe, finish, launch, seeder, signIn, signOut } from '../lib.mjs';
import { expectText, shotsKeep, toggleState } from '../auth-screens/lib/util.mjs';
import { openTab } from './helpers.js';

const s = await launch(process.argv[2], { tag: 'settings-account/restricted' });
const { page } = s;
const seed = await seeder(s.BASE);

try {
  const dora = await seed.user({ name: 'Dora Limited' });
  await seed.call('PATCH', '/api/v1/permissions/defaults', {
    permissions: { 'settings.interface': false, 'chat.system_prompt': false, 'chat.export': false, 'chat.import': false, 'chat.delete': false },
  });

  await s.step('AUTH-25: without settings.interface the General tab is read-only', async () => {
    await signIn(s, dora);
    const st = await page.evaluate(async () => (await fetch('/api/v1/me/settings')).json());
    if (st.sendWithEnter !== null || st.defaultModelIds !== null || st.voice.speed !== null) throw new Error(`typed fields: ${JSON.stringify(st)}`);
    await openTab(s, 'general', '[data-testid="settings-general-chat"]');
    await expectText(page, /Your administrator manages these settings/);
    if (!(await toggleState(page, 'Send with Enter')).disabled) throw new Error('the toggle is enabled');
    if (!(await page.$eval('[data-testid="settings-default-model"] select', (e) => e.disabled))) throw new Error('the model select is enabled');
    await shotsKeep(s, 'settings-restricted');
    await axe(s, 'settings-restricted');
  });

  await s.step('AUTH-26: without chat.system_prompt there is no prompt form', async () => {
    await openTab(s, 'prompt', '[data-testid="settings-prompt"]');
    await expectText(page, /doesn't allow custom system prompts/);
    if (await page.$('#settings-system-prompt')) throw new Error('the form is shown');
  });

  await s.step('chat export, import and delete are disabled with the reason', async () => {
    await openTab(s, 'chats', '[data-testid="settings-chats-export"]');
    for (const id of ['settings-chats-export', 'settings-chats-import', 'settings-chats-delete-all']) {
      if (!(await page.$eval(`[data-testid="${id}"]`, (e) => e.disabled))) throw new Error(`${id} is enabled`);
    }
    await expectText(page, /turned off chat export/);
    await expectText(page, /turned off chat import/);
    await expectText(page, /turned off deleting chats/);
  });

  await s.step('AUTH-28: API keys off on the server: a notice, no create button', async () => {
    await openTab(s, 'account', '[data-testid="settings-api-keys"]');
    await expectText(page, /API keys are turned off on this server/);
    if (await page.$('[data-testid="api-key-create"]')) throw new Error('create offered');
  });

  await s.step('an admin keeps every right', async () => {
    await s.goto('/', { waitFor: '[data-testid="user-menu"]' });
    await signOut(s);
    await signIn(s);
    await openTab(s, 'prompt', '#settings-system-prompt');
    await openTab(s, 'general', '[data-testid="settings-general-chat"]');
    if ((await toggleState(page, 'Send with Enter')).disabled) throw new Error('disabled for the admin');
  });

  await finish(s);
} catch (err) {
  await finish(s, err);
}
