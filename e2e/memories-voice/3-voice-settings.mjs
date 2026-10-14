// memories-voice e2e, part 3: Settings › Voice with the built-in engine (Kokoro, real model files; features/audio.md
// rules 9–12, 17; auth.md AUTH-24).
//   - AUDIO-18/19: voices grouped by language (en-US first); without espeak-ng other languages are not available
//   - AUDIO-21: preview a voice; choose it; pronunciation language; speed presets and steps of 0.05; a sample
//   - volume, fast start, playing while it arrives, sound cues (theme, volume), auto-read, model voices
//   - the shortcuts are recorded from the keyboard (and Backspace restores the default)
//   - the reading history's limit and retention
//   - AUDIO-22: a blend of two voices, weights normalised to 1, previewed, used, and dropped; at most three voices
//   - dictation is off on this server: the card says so; without `chat.tts` reading aloud is not offered
//
//   node e2e/memories-voice/3-voice-settings.mjs http://127.0.0.1:22450   (with 3-voice-settings.env)
import { axe, finish, launch, noSidewaysScroll, seeder, signIn, signOut, sleep, waitFor } from '../lib.mjs';
import { choose, clickCentered, expectText, flip, shotsKeep, toggleState } from '../auth-screens/lib/util.mjs';
import { openTab } from '../settings-account/helpers.js';
import { nextAudio, recordAudio } from './helpers.js';

const s = await launch(process.argv[2], { tag: 'memories-voice/voice-settings' });
const { page } = s;
const seed = await seeder(s.BASE);
const sent = recordAudio(page);
s.expectAbort(/^\/api\/v1\/audio\/(speech|voices\/preview)$/, 'POST');
const voice = async () => (await page.evaluate(async () => (await fetch('/api/v1/me/settings')).json())).voice;
const option = (id) => `[data-testid="voice-option"][data-voice="${id}"]`;
/** A blend as `id:weight` pairs (key order differs between databases). */
const pairs = (blend) => (blend || []).map((b) => `${b.voiceId}:${b.weight}`).join(',');

/** Set a range input's value the way a user's drag would (React listens to `input`). */
async function slide(id, value) {
  await page.$eval(`#${id}`, (el, v) => {
    Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value').set.call(el, String(v));
    el.dispatchEvent(new Event('input', { bubbles: true }));
  }, value);
}

try {
  await seed.shareModels();
  const vic = await seed.user({ name: 'Vic Voice' });

  await s.step('AUDIO-18/19: the voices are grouped by language; others need espeak-ng', async () => {
    await signIn(s, vic);
    await openTab(s, 'voice', '[data-testid="voice-picker"] [data-testid="voice-group"]');
    const langs = await page.$$eval('[data-testid="voice-group"]', (els) => els.map((e) => e.getAttribute('data-lang')));
    if (langs[0] !== 'en-US' || langs[1] !== 'en-GB') throw new Error(`groups: ${langs}`);
    const voices = await page.$$eval('[data-testid="voice-option"]', (els) => els.length);
    if (voices !== 55) throw new Error(`${voices} options (54 voices and the default)`);
    const es = await page.$eval('[data-testid="voice-group"][data-lang="es"]', (e) => ({ text: e.innerText, disabled: [...e.querySelectorAll('input')].every((i) => i.disabled) }));
    if (!/not available/.test(es.text) || !es.disabled) throw new Error(`Spanish: ${JSON.stringify(es)}`);
    if (!(await page.$eval(`${option('')} input`, (e) => e.checked))) throw new Error('the default is not chosen');
    await shotsKeep(s, 'voice-settings');
    await axe(s, 'voice-settings');
    await noSidewaysScroll(s, 'voice-settings');
  });

  await s.step('AUDIO-21: a voice is previewed, then chosen', async () => {
    const since = sent.length;
    await page.click(`${option('bf_emma')} [data-testid="voice-preview"]`);
    const req = await nextAudio(sent, 'voices/preview', since);
    if (req.body.voice !== 'bf_emma') throw new Error(`preview ${JSON.stringify(req.body)}`);
    await page.waitForSelector(`${option('bf_emma')} [aria-label="Stop preview"]`, { visible: true });
    await waitFor(async () => !(await page.$(`${option('bf_emma')} [aria-label="Stop preview"]`)), { what: 'preview ends', timeout: 30000 });
    await page.click(`${option('bf_emma')} label`);
    await waitFor(async () => (await voice()).voiceId === 'bf_emma', { what: 'voiceId' });
  });

  await s.step('pronunciation language and speed (presets, then steps of 0.05)', async () => {
    await choose(page, 'voice-language', 'en-US');
    await waitFor(async () => (await voice()).language === 'en-US', { what: 'language' });
    await choose(page, 'voice-language', '');
    await waitFor(async () => (await voice()).language === null, { what: 'language from the voice' });
    await page.click('[data-testid="voice-speed-1.5"]');
    await waitFor(async () => (await voice()).speed === 1.5, { what: 'speed 1.5' });
    await page.focus('#voice-speed-range');
    await page.keyboard.press('ArrowRight');
    await waitFor(async () => (await voice()).speed === 1.55, { what: 'speed 1.55' });
    const shown = await page.$eval('[data-testid="voice-speed"] output', (e) => e.textContent);
    if (shown !== '1.55×') throw new Error(`speed shown ${shown}`);
  });

  await s.step('"Play a sample" uses the chosen voice and speed', async () => {
    const since = sent.length;
    await clickCentered(page, '[data-testid="voice-sample"]');
    const req = await nextAudio(sent, 'voices/preview', since);
    if (req.body.voice !== 'bf_emma' || req.body.speed !== 1.55) throw new Error(`sample ${JSON.stringify(req.body)}`);
    await clickCentered(page, '[data-testid="voice-sample"]');
  });

  await s.step('volume, fast start, streaming, auto-read, model voices, sound cues', async () => {
    await slide('voice-volume', 0.8);
    await waitFor(async () => (await voice()).volume === 0.8, { what: 'volume 0.8' });
    await flip(page, 'Fast start');
    await waitFor(async () => (await voice()).fastStart === false, { what: 'fastStart' });
    await flip(page, 'Play while it arrives');
    await waitFor(async () => (await voice()).streamingPlayback === false, { what: 'streamingPlayback' });
    await flip(page, 'Read new replies aloud');
    await waitFor(async () => (await voice()).autoRead === true, { what: 'autoRead' });
    await flip(page, "Use models' own voices");
    await waitFor(async () => (await voice()).useModelVoices === false, { what: 'useModelVoices' });
    await flip(page, 'Sound cues');
    await waitFor(async () => (await voice()).soundCues.enabled === true, { what: 'cues on' });
    await choose(page, 'voice-cue-theme', 'bright');
    await waitFor(async () => (await voice()).soundCues.theme === 'bright', { what: 'cue theme' });
    await slide('voice-cue-volume', 0.5);
    await waitFor(async () => (await voice()).soundCues.volume === 0.5, { what: 'cue volume' });
    if (!(await toggleState(page, 'Sound cues')).on) throw new Error('cues toggle off');
  });

  await s.step('the shortcuts are recorded from the keyboard', async () => {
    await clickCentered(page, '[data-testid="voice-key-read"]');
    await expectText(page, /Press keys/);
    await page.keyboard.down('Control');
    await page.keyboard.down('Alt');
    await page.keyboard.press('KeyK');
    await page.keyboard.up('Alt');
    await page.keyboard.up('Control');
    await waitFor(async () => (await voice()).readSelectionShortcut === 'Ctrl+Alt+K', { what: 'Ctrl+Alt+K' });
    await clickCentered(page, '[data-testid="voice-key-read"]');
    await page.keyboard.press('Backspace');
    await waitFor(async () => (await voice()).readSelectionShortcut === 'Alt+Shift+R', { what: 'back to the default' });
  });

  await s.step('the reading history keeps up to N texts for a chosen time', async () => {
    await choose(page, 'voice-history-limit', '50');
    await waitFor(async () => (await voice()).history.limit === 50, { what: 'limit' });
    await choose(page, 'voice-history-retention', 'thirty_days');
    await waitFor(async () => (await voice()).history.retention === 'thirty_days', { what: 'retention' });
    await expectText(page, /Nothing read aloud yet/);
  });

  await s.step('AUDIO-22: a blend of two voices, normalised, previewed and used', async () => {
    await page.$eval('[data-testid="voice-blend"]', (e) => e.scrollIntoView());
    await choose(page, 'voice-blend-voice-0', 'af_heart');
    await choose(page, 'voice-blend-voice-1', 'bf_emma');
    await slide('voice-blend-weight-0', 60);
    await slide('voice-blend-weight-1', 30);
    const shown = await page.$$eval('[data-testid="voice-blend-part"] output', (els) => els.map((e) => e.textContent));
    if (shown.join() !== '67 %,33 %') throw new Error(`weights shown ${shown}`);
    await slide('voice-blend-weight-0', 70);
    const since = sent.length;
    await clickCentered(page, '[data-testid="voice-blend-preview"]');
    const req = await nextAudio(sent, 'voices/preview', since);
    if (pairs(req.body.blend) !== 'af_heart:0.7,bf_emma:0.3') throw new Error(`blend ${JSON.stringify(req.body)}`);
    await sleep(300);
    await clickCentered(page, '[data-testid="voice-blend-use"]');
    await waitFor(async () => pairs((await voice()).blend) === 'af_heart:0.7,bf_emma:0.3', { what: 'blend stored' });
    await expectText(page, /In use: Heart 70 % · Emma 30 %/);
    await expectText(page, /Your own blend is your voice/);
    await shotsKeep(s, 'voice-blend');
  });

  await s.step('a blend has at most three voices, and can be dropped', async () => {
    await clickCentered(page, '[data-testid="voice-blend-add"]');
    await waitFor(async () => (await page.$$('[data-testid="voice-blend-part"]')).length === 3, { what: 'three parts' });
    if (await page.$('[data-testid="voice-blend-add"]')) throw new Error('a fourth voice is offered');
    await clickCentered(page, '[data-testid="voice-blend-clear"]');
    await waitFor(async () => (await voice()).blend === null, { what: 'blend dropped' });
  });

  await s.step('dictation is off on this server: the card says so', async () => {
    await expectText(page, /Dictation is turned off on this server/);
  });

  await s.step('without chat.tts reading aloud is not offered', async () => {
    await seed.call('PATCH', '/api/v1/permissions/defaults', { permissions: { 'chat.tts': false } });
    const chat = await seed.chat({ title: 'Quiet', message: 'Hi' }, vic);
    await s.goto('/', { waitFor: '[data-testid="user-menu"]' });
    await signOut(s);
    await signIn(s, vic);
    await openTab(s, 'voice', '[data-testid="voice-settings"]');
    await expectText(page, /hasn't enabled reading aloud for your account/);
    await s.goto(`/c/${chat.id}`, { waitFor: '[data-testid="message-assistant"]' });
    await s.idle(300);
    if (await page.$('[data-testid="read-aloud"]')) throw new Error('read aloud offered');
  });

  await finish(s);
} catch (err) {
  await finish(s, err);
}
