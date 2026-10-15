// message-render e2e (1/2): how stored replies look and behave. Chats are seeded through `POST /chats/import`
// (`atrium.chats.v1`) with the reply shapes of Atrium API v1 (parts: reasoning, text, tool calls, code runs, files,
// embeds; citations; status steps; errors), then opened in the UI: markdown with raw HTML neutralised, code (highlighted,
// copy, download), math, progress lines, reasoning, citations and the sources panel, tool calls, code runs, generated
// files and images, embeds, an error reply.
//
//   scripts/backend.sh 22420 start && node e2e/message-render/render.mjs http://127.0.0.1:22420
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { axe, finish, launch, noSidewaysScroll, seeder, shots, signIn, sleep, waitFor } from '../lib.mjs';
import { SHOTS, importChat, reply } from '../chat-thread/lib/thread.mjs';

const BASE = process.argv[2];
const s = await launch(BASE, { tag: 'message-render', out: SHOTS });
const { page } = s;

// a 120×40 teal gradient (PNG)
const PNG =
  'data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAHgAAAAoCAIAAAC6iKlyAAAB7klEQVR42u3QaS8bAAAGYB/dd7V635dWq/ddrdZRcwshbpsRQpg5NyHE5u4mhNiY+wqxua+tIUKIkIlMZD9mf2Mf3ucnPF7e4VRvAs2HyPAhMX3JbF8K14/G86ML/JlCf5Y4gCMJ4EoD+bJAgTxIpAgSq4Il6mCpNkSmD5EbQhWmUKU5TG0N09jCdXaC3kEwOiNMCRGWJKLVRbS9INlTSY60SGdGZEImOTGb7MqhJOdSUvKoqfnU9AJaRhEtq5ieXUrPKWPkvmTkVTDzX7MKqliF1eziGnZJLaesjlNez331hlvRyKts4lU186tb+TXtgtp3groOYX2nsKFL1Ngtetsjbu4Vt3yMauuLah+QvB+UdAxLO93RXZ+iu0dlPWOy3nH5hwl532RM/1TM4FfF0LRi5JvSPav8PK8aXVSNLanHV9QTq5rJdc3UhvbLpnZ6SzfzQze7rZ/bNSzsGRYPjMtHxpVj09qpaf2necNj3jyzbJ1bvl9Yty+tO1exe9ex+ze2w1vb0Z395N5++jvu10Oc59Fx9sdx/uS8eI6//OuFaEQjGtGIRjSiEY1oRCMa0YhGNKIRjWhEIxrRiEY0ohGNaEQjGtGIRjSiEY1oRCMa0YhGNKIRjWhEIxrRiEY0ohGNaEQjGtGIRvT/F/0Pw5ja1sN2nqQAAAAASUVORK5CYII=';

const CODE = 'def half_life(n0, t, t_half):\n    """What is left after t."""\n    return n0 * 0.5 ** (t / t_half)\n';

const ANSWER = [
  '## Particle notes',
  '',
  'Alpha particles are helium nuclei [1]; beta particles are electrons [2]. Both lose energy in matter [1, 2], but [7] is not a source.',
  '',
  '- **Alpha**: stopped by paper',
  '- *Beta*: stopped by aluminium',
  '- ~~Gamma~~: needs lead or concrete',
  '',
  '> Shielding depends on the particle, not only on its energy.',
  '',
  '| Particle | Charge | Rest mass (u) | Typical range in air | Stopped by |',
  '|---|---|---|---|---|',
  '| alpha | +2 | 4.001506179 | a few centimetres | a sheet of paper |',
  '| beta | -1 | 0.000548579909 | a few metres | aluminium foil |',
  '| gamma | 0 | 0 | hundreds of metres | lead, concrete |',
  '',
  'Energy and mass: $E = mc^2$, and the range is',
  '',
  '$$',
  'R = \\int_0^{E_0} \\frac{dE}{S(E)}',
  '$$',
  '',
  '```python',
  CODE.trimEnd(),
  '```',
  '',
  'Inline `half_life(100, 10, 5)` gives 25. Read more in the [particle guide](https://example.org/particles).',
  '',
  'A long token: supercalifragilisticexpialidocious_supercalifragilisticexpialidocious_supercalifragilisticexpialidocious.',
  '',
  '<img src=x onerror="window.__mrXss=1"> <script>window.__mrXss=2</script> [click](javascript:window.__mrXss=3)',
  '',
  `![Teal gradient](${PNG})`,
].join('\n');


const LONG_PASSAGE =
  'Alpha particles are helium nuclei. They are stopped by paper. ' +
  'An alpha particle consists of two protons and two neutrons bound together, identical to a helium-4 nucleus. '.repeat(5);

const T = '2026-10-01T09:00:00.000Z';
const CITATIONS = [
  { index: 1, sourceType: 'knowledge', sourceId: 'f1', title: 'radiation.md', url: null, fileId: null, knowledgeBaseId: null, snippets: [{ text: LONG_PASSAGE, score: 0.5062, page: null, location: 'Radiation > Alpha' }, { text: 'Alpha particles lose energy quickly.', score: 0.48, page: null, location: null }] },
  { index: 2, sourceType: 'knowledge', sourceId: 'f2', title: 'beta.md', url: null, fileId: null, knowledgeBaseId: null, snippets: [{ text: 'Beta particles are electrons or positrons emitted by some nuclei.', score: 0.4967, page: 3, location: null }] },
  { index: 3, sourceType: 'web', sourceId: 'https://example.org/particles', title: 'Particle guide', url: 'https://example.org/particles', fileId: null, knowledgeBaseId: null, snippets: [{ text: 'Gamma rays are photons with high energy.', score: null, page: null, location: null }] },
];
const STEPS = [
  { id: 'q', kind: 'query_generation', text: '', done: true, error: false, hidden: false, queries: ['alpha beta particles'], links: [], count: null, startedAt: T, finishedAt: T },
  { id: 'h', kind: 'other', text: 'internal', done: true, error: false, hidden: true, queries: [], links: [], count: null, startedAt: T, finishedAt: T },
  {
    id: 'w',
    kind: 'web_search',
    text: 'Looked through {{count}} pages',
    done: true,
    error: false,
    hidden: false,
    queries: ['alpha beta particles'],
    links: [
      { url: 'https://example.org/particles', title: 'Particle guide' },
      { url: 'https://example.net/radiation', title: 'Radiation basics' },
    ],
    count: 2,
    startedAt: T,
    finishedAt: T,
  },
];
const USAGE = { inputTokens: 1200, outputTokens: 340, reasoningTokens: 80, cachedInputTokens: 0, estimated: false, modelCalls: 1, durationMs: 4200, timeToFirstTokenMs: 380 };

let err;
const ids = {};
try {
  const seed = await seeder(BASE);
  await seed.shareModels();
  const ann = await seed.user({ name: 'Ann Reader' });

  await s.step('seed chats through the API (chat import)', async () => {
    const png = await seed.file({ name: 'gradient.png', content: Buffer.from(PNG.split(',')[1], 'base64'), type: 'image/png', purpose: 'image_input' }, ann);
    const csv = await seed.file({ name: 'results.csv', content: 'decay,rate\nalpha,4\n', type: 'text/csv' }, ann);
    const ref = (f) => ({ id: f.id, name: f.name, mediaType: f.mediaType, sizeBytes: f.sizeBytes, contentUrl: `/api/v1/files/${f.id}/content` });
    ids.rich = await importChat(seed, ann, {
      title: 'Rendering showcase',
      turns: [
        [
          'Summarise the particle notes',
          reply({
            content: ANSWER,
            parts: [
              { type: 'reasoning', text: 'The user wants a **summary** of particle types. I will cite the knowledge base.', durationMs: 4000, redacted: false },
              { type: 'text', text: ANSWER },
            ],
            citations: CITATIONS,
            statusSteps: STEPS,
            usage: USAGE,
          }),
        ],
      ],
    });
    const tool = (id, name, args, status, result) => ({ type: 'tool_call', id, toolId: `server:x/${name}`, name, displayName: name, arguments: args, status, result, startedAt: T, finishedAt: T });
    ids.tools = await importChat(seed, ann, {
      title: 'Tools and code',
      turns: [
        [
          'Weather in Paris, then run the half-life script',
          reply({
            content: 'Paris is at **21 °C**. The half-life script printed `25.0%`.',
            parts: [
              tool('call_w1', 'get_weather', { city: 'Paris', units: 'c' }, 'succeeded', { text: '{"city": "Paris", "temp": 21, "units": "c"}', files: [], isError: false, truncated: false }),
              tool('c_fail', 'failing', {}, 'failed', { text: 'boom', files: [], isError: true, truncated: false }),
              tool('c_no', 'stamp', { text: 'x' }, 'denied', null),
              {
                type: 'code_execution',
                id: 'ci_1',
                language: 'python',
                code: 'left = 100 * 0.5 ** (10 / 5)\nprint(f"{left}%")',
                status: 'succeeded',
                stdout: '25.0%\n',
                stderr: '',
                result: null,
                files: [],
                durationMs: 2000,
                executedBy: 'jupyter',
              },
              { type: 'text', text: 'Paris is at **21 °C**. The half-life script printed `25.0%`.' },
              { type: 'file', file: ref(png), origin: 'code' },
              { type: 'file', file: ref(csv), origin: 'tool' },
              { type: 'embed', title: 'Forecast card', url: null, html: '<p id="inside">Sunny all week</p>' },
            ],
          }),
        ],
      ],
    });
    ids.error = await importChat(seed, ann, {
      title: 'Error reply',
      turns: [
        [
          'Hello?',
          reply({
            content: '',
            parts: [],
            status: 'failed',
            finishReason: 'error',
            error: { type: 'about:blank', title: 'Upstream error', status: 502, code: 'upstream_error', detail: 'The model provider is rate limiting requests (429). Try again in a minute.', requestId: 'r1', errors: [] },
          }),
        ],
      ],
    });
  });

  await s.step('sign in', () => signIn(s, ann));

  const openChat = async (id) => {
    await s.goto(`/c/${id}`, { waitFor: '[data-testid="message-render"]' });
    await s.idle();
  };
  const body = '[data-testid="message-assistant"] [data-testid="message-render"]';
  // Scroll the thread (not the whole page) so `sel` is at the top.
  // Screenshots reload the page (phone/desktop switch): wait for the element before scrolling to it.
  const scrollTo = async (sel) =>
    (await page.waitForSelector(sel, { visible: true, timeout: 20000 })).evaluate((el) => {
      for (let p = el.parentElement; p; p = p.parentElement) {
        if (/(auto|scroll)/.test(getComputedStyle(p).overflowY) && p.scrollHeight > p.clientHeight) {
          p.scrollTop += el.getBoundingClientRect().top - p.getBoundingClientRect().top - 12;
          return;
        }
      }
    });

  await s.step('markdown: headings, lists, quote, table, links, image; raw HTML stays text', async () => {
    await openChat(ids.rich);
    const r = await page.$eval(body, (el) => ({
      h2: el.querySelector('h2')?.textContent,
      lis: el.querySelectorAll('.message-render-md li').length,
      strong: el.querySelector('.message-render-md strong')?.textContent,
      del: el.querySelector('.message-render-md s')?.textContent,
      quote: !!el.querySelector('blockquote'),
      ths: [...el.querySelectorAll('.message-render-table th')].map((t) => t.textContent),
      tableScrollable: getComputedStyle(el.querySelector('.message-render-table')).overflowX,
      links: [...el.querySelectorAll('.message-render-md a')].map((a) => ({ href: a.getAttribute('href'), target: a.target, rel: a.rel })),
      scripts: el.querySelectorAll('script').length,
      handlers: [...el.querySelectorAll('*')].filter((n) => [...n.attributes].some((a) => a.name.startsWith('on'))).length,
      rawText: el.textContent.includes('<img src=x onerror='),
      img: (() => {
        const i = el.querySelector('.message-render-md img');
        return i && { alt: i.alt, w: i.naturalWidth, loading: i.loading };
      })(),
    }));
    if (r.h2 !== 'Particle notes') throw new Error(`h2 ${r.h2}`);
    if (r.lis !== 3 || r.strong !== 'Alpha' || r.del !== 'Gamma' || !r.quote) throw new Error(`blocks ${JSON.stringify(r)}`);
    if (r.ths.join('|') !== 'Particle|Charge|Rest mass (u)|Typical range in air|Stopped by') throw new Error(`table ${r.ths}`);
    if (r.tableScrollable !== 'auto') throw new Error(`table overflow ${r.tableScrollable}`);
    if (r.links.length !== 1 || r.links[0].href !== 'https://example.org/particles') throw new Error(`links ${JSON.stringify(r.links)}`);
    if (r.links[0].target !== '_blank' || r.links[0].rel !== 'noopener noreferrer') throw new Error(`unsafe link ${JSON.stringify(r.links[0])}`);
    if (r.scripts || r.handlers || !r.rawText) throw new Error(`raw HTML not neutralised ${JSON.stringify(r)}`);
    if (!r.img || r.img.alt !== 'Teal gradient' || r.img.loading !== 'lazy') throw new Error(`image ${JSON.stringify(r.img)}`);
    await waitFor(() => page.$eval(`${body} .message-render-md img`, (i) => i.complete && i.naturalWidth === 120), { what: 'image loaded' });
    if (await page.evaluate(() => window.__mrXss)) throw new Error('injected script ran');
  });

  await s.step('code block: highlighted, language label, copy and download', async () => {
    await waitFor(() => page.$(`${body} [data-testid="mr-code"] .hljs-keyword`), { what: 'highlight.js colours' });
    const lang = await page.$eval(`${body} .message-render-code-lang`, (e) => e.textContent);
    if (lang !== 'python') throw new Error(`language label ${lang}`);
    await s.browser.defaultBrowserContext().overridePermissions(new URL(BASE).origin, ['clipboard-read', 'clipboard-write', 'clipboard-sanitized-write']);
    await scrollTo(`${body} [data-testid="mr-code"]`);
    await page.click(`${body} [data-testid="mr-code-copy"]`);
    await waitFor(() => page.$eval(`${body} [data-testid="mr-code-copy"]`, (b) => b.getAttribute('aria-label') === 'Copied'), { what: 'copied feedback' });
    const clip = await page.evaluate(() => navigator.clipboard.readText());
    if (clip !== CODE) throw new Error(`clipboard: ${JSON.stringify(clip)}`);

    const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'mr-dl-'));
    const cdp = await s.browser.target().createCDPSession();
    await cdp.send('Browser.setDownloadBehavior', { behavior: 'allow', downloadPath: dir, eventsEnabled: true });
    await page.click(`${body} [data-testid="mr-code-download"]`);
    const file = path.join(dir, 'snippet.py');
    await waitFor(() => fs.existsSync(file) && fs.readFileSync(file, 'utf8') === CODE, { what: 'downloaded snippet.py' });
    fs.rmSync(dir, { recursive: true, force: true });
  });

  await s.step('math: KaTeX typesets inline and display formulas', async () => {
    await waitFor(() => page.$$eval(`${body} [data-testid="mr-math"] .katex`, (l) => l.length === 2), { what: 'two KaTeX formulas' });
    const r = await page.$eval(body, (el) => ({
      display: !!el.querySelector('.message-render-math-block .katex-display'),
      mathml: el.querySelectorAll('math').length,
      font: getComputedStyle(el.querySelector('.katex')).fontFamily,
    }));
    if (!r.display || r.mathml < 2) throw new Error(`math ${JSON.stringify(r)}`);
    if (!/KaTeX/.test(r.font)) throw new Error(`KaTeX CSS not applied: ${r.font}`);
    await shots(s, SHOTS, 'markdown-code-math', { prepare: () => scrollTo(`${body} .message-render-table`) });
  });

  await s.step('status line, reasoning and sources (keyboard)', async () => {
    await scrollTo(`${body}`);
    const status = await page.$eval(`${body} [data-testid="mr-status"]`, (e) => e.textContent);
    if (!/Searched 2 sites/.test(status)) throw new Error(`status ${status}`);
    await page.click(`${body} [data-testid="mr-status"] button`);
    const steps = await page.$$eval(`${body} .message-render-status-list > li`, (l) => l.map((x) => x.firstChild.textContent));
    if (steps.join(' / ') !== 'Searching for “alpha beta particles” / Searched 2 sites') throw new Error(`steps ${steps}`);
    const links = await page.$$eval(`${body} .message-render-status-links a`, (l) => l.map((a) => [a.href, a.target, a.rel].join(' ')));
    if (links.length !== 2 || !links.every((l) => / _blank noopener noreferrer$/.test(l))) throw new Error(`status links ${links}`);

    const head = `${body} [data-testid="mr-reasoning"] button`;
    const label = await page.$eval(head, (b) => [b.textContent, b.getAttribute('aria-expanded')].join('|'));
    if (label !== 'Thought for 4 seconds|false') throw new Error(`reasoning ${label}`);
    await page.focus(head);
    await page.keyboard.press('Enter');
    const thought = await page.$eval(`${body} [data-testid="mr-reasoning"] .message-render-block-body`, (e) => e.textContent);
    if (!/wants a summary of particle types/.test(thought)) throw new Error(`reasoning body ${thought}`);

    const cites = await page.$$eval(`${body} [data-testid="mr-cite"]`, (l) => l.map((b) => b.textContent));
    if (cites.join(',') !== '1,2,1,2') throw new Error(`inline citations ${cites}`);
    if (!(await page.$eval(body, (e) => e.textContent.includes('[7]')))) throw new Error('unknown [7] should stay text');
    const chips = await page.$$eval(`${body} [data-testid="mr-source-chip"]`, (l) => l.map((b) => b.textContent));
    if (chips.join('|') !== 'Source 1radiation.md|Source 2beta.md|Source 3Particle guide') throw new Error(`chips ${chips}`);
    if ((await page.$eval(`${body} [data-testid="mr-sources-all"]`, (e) => e.textContent)) !== '3 sources') throw new Error('sources count');
    await shots(s, SHOTS, 'reply-top', { prepare: () => scrollTo(body) });
    await axe(s, 'reply');
    await noSidewaysScroll(s, 'reply');
  });

  await s.step('a citation marker opens the sources panel at its source; Escape returns focus', async () => {
    const second = (await page.$$(`${body} [data-testid="mr-cite"]`))[1];
    await second.focus();
    await page.keyboard.press('Enter');
    await page.waitForSelector('[data-testid="mr-sources-panel"]', { visible: true });
    await waitFor(() => page.evaluate(() => document.activeElement?.id?.endsWith('-2')), { what: 'source 2 focused' });
    await sleep(400); // let the sheet finish sliding in before checking contrast
    const r = await page.$$eval('[data-testid="mr-source"]', (l) =>
      l.map((x) => ({ title: x.querySelector('.message-render-source-title').textContent, focus: x.classList.contains('message-render-source--focus'), passages: x.querySelectorAll('.message-render-passage').length })),
    );
    if (r.map((x) => x.title).join('|') !== 'radiation.md|beta.md|Particle guide') throw new Error(`panel ${JSON.stringify(r)}`);
    if (!r[1].focus || r[0].focus) throw new Error('focused source not marked');
    const link = await page.$eval('[data-testid="mr-source"]:nth-child(3) a', (a) => [a.href, a.target, a.rel].join(' '));
    if (link !== 'https://example.org/particles _blank noopener noreferrer') throw new Error(`source link ${link}`);
    await axe(s, 'sources-panel');
    await page.keyboard.press('Escape');
    await waitFor(async () => !(await page.$('[data-testid="mr-sources-panel"]')), { what: 'panel closed' });
    await sleep(100);
    const back = await page.evaluate(() => document.activeElement?.dataset?.mrCite);
    if (back !== '2') throw new Error(`focus returned to ${back}`);
    // The shell re-mounts the page when the layout switches to phone width, so open the panel again at each size.
    await shots(s, SHOTS, 'sources-panel', {
      prepare: async () => {
        await page.waitForSelector(`${body} [data-testid="mr-cite"]`, { visible: true });
        if (!(await page.$('[data-testid="mr-sources-panel"]'))) await page.$$eval(`${body} [data-testid="mr-cite"]`, (l) => l[1].click());
        await page.waitForSelector('[data-testid="mr-sources-panel"]', { visible: true });
        await sleep(250);
      },
    });
    await page.keyboard.press('Escape');
    await waitFor(async () => !(await page.$('[data-testid="mr-sources-panel"]')), { what: 'panel closed' });
  });

  await s.step('the sources button lists every source; long passages expand', async () => {
    // (The screenshots reloaded the page for the phone size and back: start from a settled page.)
    await openChat(ids.rich);
    await page.waitForSelector(`${body} [data-testid="mr-sources-all"]`, { visible: true });
    await page.click(`${body} [data-testid="mr-sources-all"]`);
    await page.waitForSelector('[data-testid="mr-sources-panel"]', { visible: true });
    const more = '[data-testid="mr-source"]:first-child .message-render-more';
    const before = await page.$eval('[data-testid="mr-source"]:first-child .message-render-passage-text', (p) => p.textContent.length);
    await page.click(more);
    const after = await page.$eval('[data-testid="mr-source"]:first-child .message-render-passage-text', (p) => p.textContent.length);
    if (!(after > before)) throw new Error(`passage did not expand ${before} → ${after}`);
    const score = await page.$eval('[data-testid="mr-source"]:first-child .message-render-passage-foot', (e) => e.textContent);
    if (!/Relevance 0\.51/.test(score) || !/Radiation > Alpha/.test(score)) throw new Error(`passage foot ${score}`);
    await page.click('[data-testid="mr-sources-panel"] [aria-label="Close"]');
    await waitFor(async () => !(await page.$('[data-testid="mr-sources-panel"]')), { what: 'panel closed' });
  });

  await s.step('tool calls and a code run', async () => {
    await openChat(ids.tools);
    const tools = await page.$$eval(`${body} [data-testid="mr-tool"]`, (l) => l.map((t) => [t.dataset.state, t.querySelector('button').textContent].join(':')));
    if (tools.join('|') !== 'succeeded:Used get_weather|failed:failing failed|denied:stamp was declined') throw new Error(`tools ${tools}`);
    await page.click(`${body} [data-testid="mr-tool"] button`);
    const io = await page.$eval(`${body} [data-testid="mr-tool"] .message-render-block-body`, (e) => [...e.querySelectorAll('pre code')].map((c) => c.textContent));
    if (io.length !== 2 || !io[0].includes('"city": "Paris"') || !io[1].includes('"temp": 21')) throw new Error(`tool io ${JSON.stringify(io)}`);
    const run = await page.$eval(`${body} [data-testid="mr-run"]`, (e) => ({
      head: e.querySelector('button').textContent,
      open: e.querySelector('button').getAttribute('aria-expanded'),
      code: e.querySelector('pre code')?.textContent,
      out: e.querySelector('.message-render-output')?.textContent,
    }));
    if (run.head !== 'Ran python code2 s' || run.open !== 'true' || !run.code.includes('print(f"{left}%")') || run.out !== '25.0%\n') {
      throw new Error(`code run ${JSON.stringify(run)}`);
    }
    const text = await page.$eval(`${body} > .message-render-md strong`, (e) => e.textContent);
    if (text !== '21 °C') throw new Error(`answer ${text}`);
    // Generated files: the image inline (in the images feature's viewer), the document as a download chip.
    await waitFor(() => page.$eval(`${body} [data-testid="reply-images"] img`, (i) => i.complete && i.naturalWidth === 120), { what: 'the generated image' });
    const chip = await page.$eval(`${body} [data-testid="mr-file"]`, (a) => [a.textContent, a.getAttribute('download'), /^\/api\/v1\/files\/[^/]+\/content$/.test(a.getAttribute('href'))].join('|'));
    if (!/^results\.csv/.test(chip) || !chip.endsWith('|results.csv|true')) throw new Error(`file chip ${chip}`);
    const frame = await page.$eval(`${body} iframe.message-render-embed`, (f) => [f.getAttribute('sandbox'), f.title, f.getAttribute('srcdoc')].join('|'));
    if (frame !== 'allow-scripts allow-popups|Forecast card|<p id="inside">Sunny all week</p>') throw new Error(`embed ${frame}`);
    await shots(s, SHOTS, 'tools-code', {
      prepare: async () => {
        await page.waitForSelector(`${body} [data-testid="mr-tool"]`);
        const open = await page.$eval(`${body} [data-testid="mr-tool"] button`, (b) => b.getAttribute('aria-expanded'));
        if (open !== 'true') await page.click(`${body} [data-testid="mr-tool"] button`);
        await scrollTo(body);
      },
    });
    await axe(s, 'tools-code');
    await noSidewaysScroll(s, 'tools-code');
  });

  await s.step('an error reply', async () => {
    await openChat(ids.error);
    const alert = await page.$eval(`${body} [data-testid="mr-error"]`, (e) => [e.getAttribute('role'), e.textContent].join('|'));
    if (alert !== 'alert|The model provider is rate limiting requests (429). Try again in a minute.') throw new Error(`error ${alert}`);
    await shots(s, SHOTS, 'error');
    await axe(s, 'error');
  });

  await sleep(100);
} catch (e) {
  err = e;
}
await finish(s, err);
