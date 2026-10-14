// Admin › Settings › Audio and Images on Atrium API v1: every audio knob (engines, defaults, allowed voices, limits,
// output format, sample rate, phrase cache, the built-in engine's workers, threads, unloading, style row, model file
// and its server paths), keys that never follow a new address, image generation and editing with ComfyUI workflows.
//
//   node e2e/admin-settings/4-media.mjs http://127.0.0.1:22460
import { axe, finish, launch, noSidewaysScroll, seeder, shots, signIn, waitFor } from '../lib.mjs';
import { SHOTS, choose, click, fieldError, fill, openSection, save, setSwitch } from './helpers.js';

const s = await launch(process.argv[2], { tag: 'admin-media', out: SHOTS });
const { page } = s;
const mock = `http://127.0.0.1:${Number(new URL(s.BASE).port) + 1}/v1`;
const FORM = '[data-testid="as-audio-form"]';

try {
  const seed = await seeder(s.BASE);
  await signIn(s);

  await s.step('AUDIO-31 / AUDIO-32 the built-in engine: its state, and server paths set by the environment', async () => {
    await openSection(s, 'audio');
    await page.waitForSelector('[data-testid="as-audio-state"]');
    await waitFor(() => page.$eval('[data-testid="as-audio-state"]', (e) => /Model files/.test(e.innerText) && /espeak-ng/.test(e.innerText)), { what: 'state' });
    for (const k of ['modeldir', 'optimizedmodelcachedir', 'espeakpath', 'espeakdatapath']) {
      const disabled = await page.$eval(`#as-audio-tts-kokoro-${k}`, (e) => e.disabled);
      if (!disabled) throw new Error(`${k} is editable`);
    }
    await page.waitForSelector('[data-testid="as-audio-allowed"] input[type="checkbox"]');
    await shots(s, SHOTS, 'admin-settings-audio');
    await axe(s, 'audio');
    await noSidewaysScroll(s, 'audio');
  });

  await s.step('every reading-aloud knob is saved', async () => {
    await fill(s, 'as-audio-tts-speed', '1.25');
    await choose(s, 'as-audio-tts-language', 'en-GB');
    await choose(s, 'as-audio-tts-spliton', 'paragraphs');
    await choose(s, 'as-audio-tts-format', 'opus');
    await choose(s, 'as-audio-tts-samplerate', '16000');
    await fill(s, 'as-audio-tts-maxcharsperrequest', '2000');
    await fill(s, 'as-audio-tts-dailycharsperuser', '5000');
    await setSwitch(s, FORM, 'Phrase cache', false);
    await fill(s, 'as-audio-tts-cachedays', '10');
    await choose(s, 'as-audio-tts-kokoro-precision', 'fp16');
    await choose(s, 'as-audio-tts-kokoro-unloadafter', 'after_2_minutes');
    await fill(s, 'as-audio-tts-kokoro-workers', '2');
    await fill(s, 'as-audio-tts-kokoro-onnxthreads', '4');
    await fill(s, 'as-audio-tts-kokoro-styleindex', '7');
    const voices = await page.$$eval('[data-testid="as-audio-allowed"] input[type="checkbox"]', (cs) => cs.slice(0, 2).map((c) => c.dataset.voice));
    for (const v of voices) await page.$eval(`[data-testid="as-audio-allowed"] input[data-voice="${v}"]`, (c) => c.click());
    await fill(s, 'as-audio-stt-maxdurationseconds', '300');
    await save(s, 'audio');
    const a = await seed.call('GET', '/api/v1/admin/settings/audio');
    const t = a.tts;
    const want = {
      speed: 1.25,
      language: 'en-GB',
      splitOn: 'paragraphs',
      format: 'opus',
      sampleRate: 16000,
      maxCharsPerRequest: 2000,
      dailyCharsPerUser: 5000,
      cacheEnabled: false,
      cacheDays: 10,
    };
    for (const [k, v] of Object.entries(want)) if (t[k] !== v) throw new Error(`tts.${k} = ${JSON.stringify(t[k])}, want ${v}`);
    const k = t.kokoro;
    if (k.precision !== 'fp16' || k.unloadAfter !== 'after_2_minutes' || k.workers !== 2 || k.onnxThreads !== 4 || k.styleIndex !== 7) throw new Error(JSON.stringify(k));
    if (JSON.stringify(t.allowedVoices) !== JSON.stringify(voices)) throw new Error(`allowed ${t.allowedVoices} want ${voices}`);
    if (a.stt.maxDurationSeconds !== 300) throw new Error('stt duration');
  });

  await s.step('the style row can be cleared again (automatic)', async () => {
    await fill(s, 'as-audio-tts-kokoro-styleindex', '');
    await save(s, 'audio');
    if ((await seed.call('GET', '/api/v1/admin/settings/audio')).tts.kokoro.styleIndex !== null) throw new Error('style row not cleared');
  });

  await s.step('AUDIO-27 a speech service needs a default voice; with one it is saved, the key masked', async () => {
    await choose(s, 'as-audio-tts-engine', 'openai');
    await click(s, '[data-testid="as-audio-save"]');
    await waitFor(async () => /default voice/.test((await fieldError(s, 'as-audio-tts-voice')) || ''), { what: 'voice needed' });
    await fill(s, 'as-audio-tts-openai-baseurl', mock);
    await fill(s, 'as-audio-tts-openai-apikey', 'sk-speech');
    await fill(s, 'as-audio-tts-voice', 'alloy');
    await fill(s, 'as-audio-tts-openai-voices', 'alloy, verse');
    await save(s, 'audio');
    const t = (await seed.call('GET', '/api/v1/admin/settings/audio')).tts;
    if (t.engine !== 'openai' || t.voice !== 'alloy' || t.openai.apiKey !== '********' || JSON.stringify(t.openai.voices) !== '["alloy","verse"]') throw new Error(JSON.stringify(t.openai));
  });

  await s.step('AUDIO-30 the stored key does not follow a new service address', async () => {
    s.expectHttp(422, /^\/api\/v1\/admin\/settings\/audio$/, 'PATCH');
    await fill(s, 'as-audio-tts-openai-baseurl', 'https://speech.example.com/v1');
    await click(s, '[data-testid="as-audio-save"]');
    await waitFor(async () => !!(await fieldError(s, 'as-audio-tts-openai-apikey')), { what: 'secret_required' });
    if ((await seed.call('GET', '/api/v1/admin/settings/audio')).tts.openai.baseUrl !== mock) throw new Error('changed anyway');
    await click(s, '[data-testid="as-audio-discard"]');
  });

  await s.step('dictation through a transcription service', async () => {
    await choose(s, 'as-audio-stt-engine', 'openai');
    await fill(s, 'as-audio-stt-openai-baseurl', mock);
    await fill(s, 'as-audio-stt-openai-apikey', 'sk-stt');
    await fill(s, 'as-audio-stt-model', 'whisper-1');
    await fill(s, 'as-audio-stt-models', 'whisper-large, whisper-small');
    await save(s, 'audio');
    const st = (await seed.call('GET', '/api/v1/admin/settings/audio')).stt;
    if (st.engine !== 'openai' || st.model !== 'whisper-1' || st.models.length !== 2) throw new Error(JSON.stringify(st));
    const features = (await (await fetch(`${s.BASE}/api/v1/instance`)).json()).features;
    if (!features.speech_to_text) throw new Error('speech_to_text not on');
  });

  await s.step('image generation: the size rule, then saved with the key masked', async () => {
    await openSection(s, 'images');
    await setSwitch(s, '[data-testid="as-images-generation"]', 'Image generation', true);
    await choose(s, 'as-images-generation-engine', 'openai');
    await fill(s, 'as-images-generation-model', 'gpt-image-1');
    await fill(s, 'as-images-generation-size', '1024 x 1024');
    await fill(s, 'as-images-generation-openai-baseurl', mock);
    await fill(s, 'as-images-generation-openai-apikey', 'sk-img');
    await click(s, '[data-testid="as-images-save"]');
    await waitFor(async () => /without spaces/.test((await fieldError(s, 'as-images-generation-size')) || ''), { what: 'size rule' });
    await fill(s, 'as-images-generation-size', '1536x1024');
    await save(s, 'images');
    const g = (await seed.call('GET', '/api/v1/admin/settings/images')).generation;
    if (!g.enabled || g.size !== '1536x1024' || g.openai.apiKey !== '********') throw new Error(JSON.stringify(g));
    await shots(s, SHOTS, 'admin-settings-images');
    await axe(s, 'images');
  });

  await s.step('IMG-21 image editing with ComfyUI: the JSON fields are checked, the node map against the workflow', async () => {
    s.expectHttp(422, /^\/api\/v1\/admin\/settings\/images$/, 'PATCH');
    await setSwitch(s, '[data-testid="as-images-edit"]', 'Image editing', true);
    await choose(s, 'as-images-edit-engine', 'comfyui');
    await fill(s, 'as-images-edit-comfyui-baseurl', 'http://127.0.0.1:8188');
    await fill(s, 'as-images-edit-comfyui-workflow', '{ not json');
    await click(s, '[data-testid="as-images-save"]');
    await waitFor(async () => /valid JSON/.test((await fieldError(s, 'as-images-edit-comfyui-workflow')) || ''), { what: 'json check' });
    await fill(s, 'as-images-edit-comfyui-workflow', '{"6": {"class_type": "CLIPTextEncode", "inputs": {"text": ""}}}');
    await fill(s, 'as-images-edit-comfyui-nodes', '[{"input": "prompt", "nodeIds": ["99"]}]');
    await click(s, '[data-testid="as-images-save"]');
    await waitFor(() => page.$eval('[data-testid="as-images-form"]', (f) => /need attention|99/.test(f.innerText)), { what: 'unknown node refused' });
    await fill(s, 'as-images-edit-comfyui-nodes', '[{"input": "prompt", "nodeIds": ["6"]}]');
    await save(s, 'images');
    const e = (await seed.call('GET', '/api/v1/admin/settings/images')).edit;
    if (!e.enabled || e.engine !== 'comfyui' || e.comfyui.nodes[0].nodeIds[0] !== '6') throw new Error(JSON.stringify(e));
  });
} catch (e) {
  await finish(s, e);
}
await finish(s);
