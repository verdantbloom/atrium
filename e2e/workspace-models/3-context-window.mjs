// Context windows (features/context-usage.md rule 14, CTX-12): the admin's model settings and the workspace model
// editor show the window in use and where it comes from; an override is stored as `params.contextWindow` and the
// model then reports it with the source `admin`.
import { axe, finish, launch, seeder, signIn, sleep, waitFor } from '../lib.mjs';
import { USAGE_FAILS } from '../chat-thread/lib/usage.mjs';
import { choose, fill, openEditor, save } from './helpers.js';

const s = await launch(process.argv[2], { tag: 'models-context-window', out: USAGE_FAILS });
const { page } = s;
const P = 'admin-connections-models';
const hint = (id) => page.$eval(`#${id}-hint`, (e) => e.textContent.trim()).catch(() => null);

async function waitHint(id, re) {
  try {
    return await waitFor(async () => ((await hint(id)) && re.test(await hint(id)) ? hint(id) : null), { what: `hint of ${id}` });
  } catch (e) {
    throw new Error(`${e.message}: "${await hint(id)}"`);
  }
}

try {
  const seed = await seeder(s.BASE);
  await seed.shareModels(['mock', 'mock-reasoner', 'mock-tools']);
  await signIn(s);

  await s.step('CTX-12: an unknown window, then the admin’s value with the source “set here”', async () => {
    const before = (await seed.models()).find((m) => m.id === 'mock');
    if (before.contextWindow !== null || before.contextWindowSource !== 'unknown') throw new Error(`mock: ${before.contextWindow} ${before.contextWindowSource}`);
    await s.goto('/admin/models', { waitFor: `[data-testid="${P}-model-row"][data-model-id="mock"]` });
    await page.$eval(`[data-testid="${P}-model-row"][data-model-id="mock"] [data-testid="${P}-model-edit"]`, (b) => b.click());
    await page.waitForSelector(`[data-testid="${P}-model-dialog"]`, { visible: true });
    await waitHint(`${P}-model-contextWindow`, /^Now unknown/);
    await fill(s, `#${P}-model-contextWindow`, '32768');
    await page.$eval(`[data-testid="${P}-model-save"]`, (b) => b.click());
    await waitFor(async () => !(await page.$(`[data-testid="${P}-model-dialog"]`)), { what: 'the dialog to close' });
    const after = (await seed.models()).find((m) => m.id === 'mock');
    if (after.contextWindow !== 32768 || after.contextWindowSource !== 'admin') throw new Error(`mock: ${after.contextWindow} ${after.contextWindowSource}`);
    await page.$eval(`[data-testid="${P}-model-row"][data-model-id="mock"] [data-testid="${P}-model-edit"]`, (b) => b.click());
    await page.waitForSelector(`[data-testid="${P}-model-dialog"]`, { visible: true });
    await waitHint(`${P}-model-contextWindow`, /^Now 32,768 tokens, set here\./);
    await sleep(400); // the dialog fades in: measure contrast once it is opaque
    await axe(s, 'model-dialog-window');
    await page.keyboard.press('Escape');
  });

  const ID = 'coast-helper';
  await s.step('a workspace model shows its base model’s window, and keeps its own', async () => {
    await s.goto('/workspace/models/new', { waitFor: '#workspace-models-name' });
    await s.idle();
    await page.type('#workspace-models-name', 'Coast helper');
    await choose(s, '#workspace-models-base', 'mock');
    await waitHint('workspace-models-param-contextWindow', /^Now 32,768 tokens, set on the model\. Empty: the base model's window\.$/);
    await fill(s, '#workspace-models-param-contextWindow', '8000');
    await save(s);
    await waitFor(async () => (await seed.models()).some((m) => m.id === ID), { what: 'the model' });
    const m = (await seed.models()).find((x) => x.id === ID);
    if (m.contextWindow !== 8000 || m.contextWindowSource !== 'admin' || m.params.contextWindow !== 8000) throw new Error(`${ID}: ${m.contextWindow} ${m.contextWindowSource}`);
    await openEditor(s, ID);
    await waitHint('workspace-models-param-contextWindow', /^Now 8,000 tokens, set on the model\./);
  });
} catch (err) {
  await finish(s, err);
}
await finish(s);
