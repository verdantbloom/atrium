// Admin › Settings › Audio (engines, a voice is required, the server's voice list), Images (engine, model, size
// rules the server enforces), Code execution (Jupyter URL, sign-in, time limit).
import { launch, signIn, shots, axe, noSidewaysScroll, apiToken, finish, waitFor } from '../lib.mjs';
import { SHOTS, expectText, openSection, fill, setToggle, choose, chosen, saveForm, saveRejected, apiWait, scrollTo, apiOf } from './helpers.js';

const base = process.argv[2];
const port = Number(new URL(base).port);
const mockUrl = `http://127.0.0.1:${port + 1}/v1`;
const s = await launch(base, { tag: 'admin-settings:media', out: SHOTS });
const { page } = s;
const AUDIO = '[data-testid="as-audio-form"]';
const IMAGES = '[data-testid="as-images-form"]';
const CODE = '[data-testid="as-code-form"]';

let err;
let call;
let audioBefore;
let imagesBefore;
let codeBefore;
try {
  call = apiOf(base, await apiToken(base));
  audioBefore = await call('GET', '/api/v1/audio/config');
  imagesBefore = await call('GET', '/api/v1/images/config');
  codeBefore = await call('GET', '/api/v1/configs/code_execution');
  const publicFeatures = async () =>
    (await (await fetch(`${base}/api/config`, { headers: { Authorization: `Bearer ${await apiToken(base)}` } })).json()).features;

  await s.step('sign in and open Audio', async () => {
    await signIn(s);
    await openSection(s, 'audio');
    await expectText(s, /Speech to text/);
    await expectText(s, /Replies aren't read aloud by the server/);
  });

  await s.step('audio: a remote speech engine needs a voice', async () => {
    await choose(s, AUDIO, 'Engine', 'openai'); // the first "Engine" select is speech to text
    await page.waitForSelector('#as-audio-stt-openai_api_base_url', { visible: true });
    await fill(s, '#as-audio-stt-openai_api_base_url', mockUrl);
    await fill(s, '#as-audio-stt-model', 'whisper-1');
    // the text-to-speech engine select is the second one labelled "Engine"
    const ttsId = await page.$$eval(`${AUDIO} label`, (ls) => ls.filter((l) => l.textContent.trim() === 'Engine')[1].htmlFor);
    await page.select(`[id="${ttsId}"]`, 'openai');
    await page.waitForSelector('#as-audio-tts-openai_api_base_url', { visible: true });
    await fill(s, '#as-audio-tts-openai_api_base_url', mockUrl);
    await fill(s, '#as-audio-tts-openai_api_key', 'mock');
    await fill(s, '#as-audio-tts-voice', '');
    await expectText(s, /Save to load this engine's voices/);
    await saveRejected(s, 'audio', '#as-audio-tts-voice', /Choose a voice/);
  });

  await s.step('audio: save; the voice list of the saved engine is offered', async () => {
    await fill(s, '#as-audio-tts-voice', 'nova');
    await saveForm(s, 'audio');
    const a = await apiWait(() => call('GET', '/api/v1/audio/config'), (x) => x.tts.ENGINE === 'openai' && x.stt.ENGINE === 'openai', 'audio saved');
    if (a.tts.VOICE !== 'nova' || a.tts.OPENAI_API_BASE_URL !== mockUrl || a.stt.MODEL !== 'whisper-1') throw new Error(JSON.stringify(a).slice(0, 400));
    // untouched settings went back unchanged
    if (JSON.stringify(a.stt.ALLOWED_EXTENSIONS) !== JSON.stringify(audioBefore.stt.ALLOWED_EXTENSIONS)) throw new Error('stt extensions changed');
    // after saving, the server lists the engine's voices: the voice becomes a choice
    await waitFor(async () => (await chosen(s, AUDIO, 'Voice')) === 'nova', { what: 'voice select shows nova' });
    const options = await page.$$eval(`${AUDIO} select option`, (os) => os.map((o) => o.value));
    if (!options.includes('alloy')) throw new Error(`voices: ${options.join(',')}`);
    await shots(s, SHOTS, 'audio');
    await openSection(s, 'audio');
    await axe(s, 'audio');
    await noSidewaysScroll(s, 'audio');
  });

  await s.step('images: size rules the server enforces are checked first', async () => {
    await openSection(s, 'images');
    await setToggle(s, IMAGES, 'Image creation', true);
    await choose(s, IMAGES, 'Engine', 'openai');
    await fill(s, '#as-images-image_generation_model', 'dall-e-3');
    await fill(s, '#as-images-image_size', 'auto');
    await saveRejected(s, 'images', '#as-images-image_size', /only works with gpt-image/);
    await fill(s, '#as-images-image_size', '512 x 512');
    await saveRejected(s, 'images', '#as-images-image_size', /without spaces/);
    if ((await call('GET', '/api/v1/images/config')).ENABLE_IMAGE_GENERATION) throw new Error('an invalid form was sent');
  });

  await s.step('images: save; image creation shows up in the public config', async () => {
    await fill(s, '#as-images-image_size', '1024x1024');
    await fill(s, '#as-images-images_openai_api_base_url', mockUrl);
    await saveForm(s, 'images');
    const i = await apiWait(() => call('GET', '/api/v1/images/config'), (x) => x.ENABLE_IMAGE_GENERATION === true, 'images saved');
    if (i.IMAGE_SIZE !== '1024x1024' || i.IMAGE_GENERATION_MODEL !== 'dall-e-3' || i.IMAGES_OPENAI_API_BASE_URL !== mockUrl) throw new Error(JSON.stringify(i).slice(0, 300));
    if (i.COMFYUI_WORKFLOW !== imagesBefore.COMFYUI_WORKFLOW) throw new Error('the ComfyUI workflow changed');
    await apiWait(publicFeatures, (f) => f.enable_image_generation === true, 'public config');
    await shots(s, SHOTS, 'images');
    await openSection(s, 'images');
    await axe(s, 'images');
    await noSidewaysScroll(s, 'images');
  });

  await s.step('code execution: Jupyter needs a URL, its token and a sane time limit', async () => {
    await openSection(s, 'code');
    await choose(s, CODE, 'Runs in', 'jupyter'); // the first "Runs in" is code execution
    await page.waitForSelector('#as-code-code_execution_jupyter_url', { visible: true });
    await choose(s, CODE, 'Sign-in', 'token');
    await page.waitForSelector('#as-code-code_execution_jupyter_auth_token', { visible: true });
    await fill(s, '#as-code-code_execution_jupyter_timeout', '0');
    await saveRejected(s, 'code', '#as-code-code_execution_jupyter_url', /Enter a URL/);
    await expectText(s, /Enter the token\./);
    await expectText(s, /Must be 1 or more\./);
    await fill(s, '#as-code-code_execution_jupyter_url', `http://127.0.0.1:${port + 9}`);
    await fill(s, '#as-code-code_execution_jupyter_auth_token', 'jupyter-token');
    await fill(s, '#as-code-code_execution_jupyter_timeout', '30');
    await saveForm(s, 'code');
    const c = await apiWait(() => call('GET', '/api/v1/configs/code_execution'), (x) => x.CODE_EXECUTION_ENGINE === 'jupyter', 'code saved');
    if (c.CODE_EXECUTION_JUPYTER_TIMEOUT !== 30 || c.CODE_EXECUTION_JUPYTER_AUTH_TOKEN !== 'jupyter-token') throw new Error(JSON.stringify(c));
    if (c.CODE_INTERPRETER_ENGINE !== codeBefore.CODE_INTERPRETER_ENGINE) throw new Error('interpreter changed');
    await shots(s, SHOTS, 'code');
    await openSection(s, 'code');
    await scrollTo(s, CODE);
    await axe(s, 'code');
    await noSidewaysScroll(s, 'code');
  });
} catch (e) {
  err = e;
} finally {
  try {
    if (audioBefore) await call('POST', '/api/v1/audio/config/update', audioBefore);
    if (imagesBefore) {
      const { USER_PERMISSIONS, ...img } = imagesBefore;
      await call('POST', '/api/v1/images/config/update', img);
    }
    if (codeBefore) await call('POST', '/api/v1/configs/code_execution', codeBefore);
  } catch (e) {
    console.error(`[admin-settings:media] cleanup failed: ${e}`);
  }
}
await finish(s, err);
