// ADMIN-8 settings the server's environment pins: shown, not editable, and the server refuses a change.
// Its backend runs with 11-locked.env (ATRIUM_SETTINGS_ENV_WINS=true, ATRIUM_GENERAL_CHANNELS_ENABLED=false).
//
//   node e2e/admin-settings/11-locked.mjs http://127.0.0.1:22460
import { finish, launch, seeder, signIn } from '../lib.mjs';
import { SHOTS, openSection, save, setSwitch, switchState } from './helpers.js';

const s = await launch(process.argv[2], { tag: 'admin-locked', out: SHOTS });
const { page } = s;
const FORM = '[data-testid="as-general-form"]';
const channels = () => page.evaluateHandle((f) => [...document.querySelectorAll(`${f} button[role="switch"]`)].find((b) => b.getAttribute('aria-label') === 'Channels'), FORM);

try {
  const seed = await seeder(s.BASE);
  await signIn(s);

  await s.step('ADMIN-8 a field set by the environment is listed as locked and refused', async () => {
    const g = await seed.call('GET', '/api/v1/admin/settings/general');
    if (!g.lockedFields.some((f) => /channelsEnabled$/.test(f)) || g.channelsEnabled !== false) throw new Error(JSON.stringify(g));
    const refused = await seed.call('PATCH', '/api/v1/admin/settings/general', { channelsEnabled: true }).then(() => null, (e) => e);
    if (refused?.status !== 409 || refused.code !== 'settings.locked') throw new Error(`${refused?.status} ${refused?.code}`);
  });

  await s.step('the page shows it set by the environment and does not let it change', async () => {
    await openSection(s, 'general');
    const disabled = await (await channels()).evaluate((b) => b.getAttribute('aria-disabled') === 'true');
    if (!disabled) throw new Error('the switch is enabled');
    const row = await (await channels()).evaluate((b) => b.closest('.admin-settings-row').innerText);
    if (!/server's environment/.test(row)) throw new Error(`no hint: ${row}`);
    await (await channels()).evaluate((b) => b.click());
    if (await switchState(s, FORM, 'Channels')) throw new Error('it switched');
    // other fields stay editable
    await setSwitch(s, FORM, 'Notes', false);
    await save(s, 'general');
    await page.screenshot({ path: `${SHOTS}/admin-settings-locked-1440.png` });
  });
} catch (e) {
  await finish(s, e);
}
await finish(s);
