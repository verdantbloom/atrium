// Performance checks on the real backend (numbers are printed as `[perf] ...` lines and asserted against budgets):
//   1. the first load of the shell: script/CSS/font bytes, time until the composer takes input (time to interactive)
//      and the long tasks on the way; heavy libraries (highlight.js, KaTeX, CodeMirror, Yjs) are not loaded;
//   2. a 200-chat sidebar: first page rendered, infinite scroll down to all 200 rows, frame times while scrolling;
//   3. a 500-message chat (code blocks, lists, tables, maths in the replies): time to the last message on screen,
//      frame times while scrolling from the bottom to the top and back, and reload of its deep link.
import { randomUUID } from 'node:crypto';
import { api, apiToken, finish, launch, signIn, sleep, waitFor } from '../lib.mjs';

const BASE = process.argv[2];
const s = await launch(BASE, { tag: 'perf', out: process.env.ATRIUM_SHOTS || 'reports/atrium-journeys' });
const { page } = s;
const token = await apiToken(BASE);
const results = {};
const report = (k, v) => {
  results[k] = v;
  console.error(`[perf] ${k}: ${typeof v === 'number' ? Math.round(v * 10) / 10 : JSON.stringify(v)}`);
};

/** Frame times (ms) while `drive()` runs inside the page; returns {frames, p50, p95, max, over50}. */
async function frames(drive) {
  await page.evaluate(() => {
    window.__frames = [];
    let last = performance.now();
    window.__frameStop = false;
    const tick = (t) => {
      window.__frames.push(t - last);
      last = t;
      if (!window.__frameStop) requestAnimationFrame(tick);
    };
    requestAnimationFrame(tick);
  });
  await drive();
  const f = await page.evaluate(() => {
    window.__frameStop = true;
    return window.__frames.slice(1);
  });
  const sorted = [...f].sort((a, b) => a - b);
  const q = (p) => sorted[Math.min(sorted.length - 1, Math.floor(p * sorted.length))] || 0;
  return { frames: f.length, p50: q(0.5), p95: q(0.95), max: sorted[sorted.length - 1] || 0, over50: f.filter((x) => x > 50).length };
}

/** Scroll element `sel` from its current position to `to` ('top' | 'bottom') in steps, one per animation frame. */
const scrollSteps = (sel, to, step) =>
  page.evaluate(
    (sel, to, step) =>
      new Promise((resolve) => {
        const el = document.querySelector(sel);
        const go = () => {
          const before = el.scrollTop;
          el.scrollTop = to === 'top' ? before - step : before + step;
          const done = to === 'top' ? el.scrollTop <= 0 : el.scrollTop + el.clientHeight >= el.scrollHeight - 1;
          if (done || el.scrollTop === before) resolve();
          else requestAnimationFrame(go);
        };
        requestAnimationFrame(go);
      }),
    sel,
    to,
    step,
  );

function reply(i) {
  const kinds = [
    `Here is step ${i} in prose. It explains the idea in a couple of sentences so the row wraps over a few lines on a narrow screen, like a real answer would.`,
    `A list for ${i}:\n\n- first point\n- second point with \`inline code\`\n- third point\n\n1. one\n2. two`,
    `Code for ${i}:\n\n\`\`\`kotlin\nfun answer${i}(x: Int): Int {\n    val y = x * 2\n    return y + ${i}\n}\n\`\`\`\n\nThat returns twice the input plus ${i}.`,
    `| key | value |\n|---|---|\n| a | ${i} |\n| b | ${i * 2} |\n\nA small table.`,
    `Maths for ${i}: $$e^{i\\pi} + 1 = 0$$ and inline $a^2 + b^2 = c^2$.`,
  ];
  return kinds[i % kinds.length];
}

let bigChat;
try {
  await s.step('seed: 200 chats and one chat with 500 messages', async () => {
    for (let i = 0; i < 199; i += 10) {
      await Promise.all(
        Array.from({ length: Math.min(10, 199 - i) }, (_, k) =>
          api(BASE, token, 'POST', '/api/v1/chats/new', {
            chat: { title: `Perf chat ${String(i + k + 1).padStart(3, '0')}`, models: ['mock'], history: { currentId: null, messages: {} }, messages: [], tags: [], files: [], timestamp: Date.now() },
          }),
        ),
      );
    }
    const messages = {};
    let parent = null;
    const t0 = 1760000000;
    for (let i = 1; i <= 250; i++) {
      const u = randomUUID();
      const a = randomUUID();
      messages[u] = { id: u, parentId: parent, childrenIds: [a], role: 'user', content: `Question ${i}: how does part ${i} work?`, timestamp: t0 + i * 2, models: ['mock'] };
      messages[a] = { id: a, parentId: u, childrenIds: [], role: 'assistant', content: reply(i), model: 'mock', done: true, timestamp: t0 + i * 2 + 1 };
      if (parent) messages[parent].childrenIds = [u];
      parent = a;
    }
    const chat = await api(BASE, token, 'POST', '/api/v1/chats/new', {
      chat: { title: 'Five hundred messages', models: ['mock'], history: { currentId: parent, messages }, messages: [], tags: [], files: [], timestamp: Date.now() },
    });
    bigChat = chat.id;
    const listed = await api(BASE, token, 'GET', '/api/v1/chats/all/db').catch(() => null);
    if (listed && listed.length < 200) throw new Error(`only ${listed.length} chats stored`);
  });

  await s.step('sign in', () => signIn(s));

  await s.step('shell: first load, bytes, time to interactive, no heavy libraries', async () => {
    await page.setCacheEnabled(false);
    await page.evaluate(() => {
      window.__longTasks = [];
    });
    await page.evaluateOnNewDocument(() => {
      window.__longTasks = [];
      try {
        new PerformanceObserver((l) => {
          for (const e of l.getEntries()) window.__longTasks.push(e.duration);
        }).observe({ type: 'longtask', buffered: true });
      } catch {}
    });
    await s.navigating(() => page.goto(`${s.BASE}/`, { waitUntil: 'domcontentloaded' }));
    const tti = await page.waitForFunction(
      () => {
        const ta = document.querySelector('[data-testid="composer-input"], .composer textarea, textarea');
        const side = document.querySelector('[data-testid="sidebar-chats"] li, [data-testid="sidebar-chats"] a');
        return ta && !ta.disabled && ta.offsetParent && side ? performance.now() : 0;
      },
      { polling: 'raf', timeout: 20000 },
    );
    report('shell.timeToInteractiveMs', await tti.jsonValue());
    await s.idle();
    const res = await page.evaluate(() => {
      const nav = performance.getEntriesByType('navigation')[0];
      const all = performance.getEntriesByType('resource');
      const sum = (f) => all.filter(f).reduce((a, r) => a + (r.encodedBodySize || 0), 0);
      return {
        domContentLoadedMs: nav.domContentLoadedEventEnd,
        loadMs: nav.loadEventEnd,
        scriptBytes: sum((r) => r.initiatorType === 'script' || /\.js(\?|$)/.test(r.name)),
        cssBytes: sum((r) => /\.css(\?|$)/.test(r.name)),
        fontBytes: sum((r) => /\.woff2?(\?|$)/.test(r.name)),
        chunks: all.filter((r) => r.name.includes('/chunks/')).map((r) => r.name.split('/').pop()),
        longTasks: window.__longTasks.length,
        longTaskMs: Math.round(window.__longTasks.reduce((a, b) => a + b, 0)),
      };
    });
    for (const [k, v] of Object.entries(res)) report(`shell.${k}`, v);
    const heavy = await page.evaluate(() => performance.getEntriesByType('resource').filter((r) => /highlight|katex|codemirror|yjs/i.test(r.name)).map((r) => r.name));
    if (heavy.length) throw new Error(`heavy libraries on the first load: ${heavy.join(', ')}`);
    if (res.chunks.length) throw new Error(`lazy chunks loaded on the empty shell: ${res.chunks.join(', ')}`);
    if (results['shell.timeToInteractiveMs'] > 5000) throw new Error('shell took over 5 s to take input');
    await page.setCacheEnabled(true);
  });

  await s.step('sidebar: 200 chats, infinite scroll, smooth', async () => {
    const list = '[data-testid="sidebar-chats"]';
    await page.waitForSelector(`${list} li`, { visible: true });
    const first = await page.$$eval(`${list} li`, (l) => l.length);
    report('sidebar.firstPageRows', first);
    // The scroller is the sidebar's scrolling ancestor of the list.
    await page.evaluate((list) => {
      let el = document.querySelector(list);
      while (el && !(el.scrollHeight > el.clientHeight && /(auto|scroll)/.test(getComputedStyle(el).overflowY))) el = el.parentElement;
      el.setAttribute('data-perf-scroller', '1');
    }, list);
    const t0 = Date.now();
    const f = await frames(async () => {
      await waitFor(
        async () => {
          await scrollSteps('[data-perf-scroller]', 'bottom', 120);
          await sleep(150);
          return (await page.$$eval(`${list} li`, (l) => l.length)) >= 200;
        },
        { timeout: 30000, interval: 50, what: '200 sidebar rows' },
      );
    });
    report('sidebar.allRowsMs', Date.now() - t0);
    report('sidebar.rows', await page.$$eval(`${list} li`, (l) => l.length));
    report('sidebar.scrollFrames', f);
    const back = await frames(() => scrollSteps('[data-perf-scroller]', 'top', 120));
    report('sidebar.scrollUpFrames', back);
    if (back.p95 > 50) throw new Error(`sidebar scroll p95 frame ${back.p95} ms`);
  });

  await s.step('chat: 500 messages open, scroll smoothly, reload', async () => {
    const thread = '[data-testid="chat-thread"]';
    const count = () => page.$$eval('[data-testid="message-user"], [data-testid="message-assistant"]', (l) => l.length);
    const t0 = Date.now();
    await s.goto(`/c/${bigChat}`, { waitFor: '[data-testid="message-assistant"]' });
    await page.waitForFunction((thread) => /Question 250/.test(document.querySelector(thread)?.innerText || ''), { timeout: 30000 }, thread);
    report('chat500.openMs', Date.now() - t0);
    await s.idle();
    // chat-thread draws the last messages first and adds earlier ones as the reader scrolls up.
    report('chat500.renderedAtOpen', await count());
    report('chat500.domNodesAtOpen', await page.evaluate((thread) => document.querySelectorAll(`${thread} *`).length, thread));
    const t1 = Date.now();
    const up = await frames(() =>
      waitFor(
        async () => {
          await scrollSteps(thread, 'top', 400);
          await sleep(100);
          return (await count()) >= 500;
        },
        { timeout: 60000, interval: 50, what: 'all 500 messages after scrolling up' },
      ),
    );
    report('chat500.scrollToFirstMs', Date.now() - t1);
    report('chat500.scrollUpFrames', up);
    await scrollSteps(thread, 'top', 100000);
    // Far rows use `content-visibility: auto` (skipped rows have no innerText but stay in the page for find-in-page).
    const first = await page.$eval('[data-testid="message-user"]', (e) => e.textContent.slice(0, 200));
    if (!/Question 1: how does part 1 work/.test(first)) {
      throw new Error(`the first question is not in the page after scrolling to the top (first row: ${first})`);
    }
    report('chat500.domNodesAll', await page.evaluate((thread) => document.querySelectorAll(`${thread} *`).length, thread));
    // Worst case: every message drawn.
    const down = await frames(() => scrollSteps(thread, 'bottom', 400));
    report('chat500.scrollDownAllFrames', down);
    const up2 = await frames(() => scrollSteps(thread, 'top', 400));
    report('chat500.scrollUpAllFrames', up2);
    const heap = await page.evaluate(() => (performance.memory ? Math.round(performance.memory.usedJSHeapSize / 1048576) : null));
    report('chat500.heapMB', heap);
    if (down.p95 > 50 || up2.p95 > 50) throw new Error(`chat scroll p95 frame down ${down.p95} / up ${up2.p95} ms`);
    const t2 = Date.now();
    await s.navigating(() => page.reload({ waitUntil: 'domcontentloaded' }));
    await page.waitForFunction((thread) => /Question 250/.test(document.querySelector(thread)?.innerText || ''), { timeout: 30000 }, thread);
    report('chat500.reloadMs', Date.now() - t2);
    if (results['chat500.openMs'] > 8000) throw new Error('the 500-message chat took over 8 s to open');
  });

  console.error(`[perf] RESULTS ${JSON.stringify(results)}`);
  await finish(s);
} catch (err) {
  await finish(s, err);
}
