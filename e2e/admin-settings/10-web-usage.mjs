// Admin › Settings › Web search and Usage on Atrium API v1: a provider tried with unsaved values, saved and turned
// on, the domain filter, page loading; usage figures of the last 30 days, the CSV export and prices.
//
//   node e2e/admin-settings/10-web-usage.mjs http://127.0.0.1:22460
import http from 'node:http';
import { axe, finish, launch, noSidewaysScroll, seeder, shots, signIn, waitFor } from '../lib.mjs';
import { SHOTS, choose, click, fieldError, fill, openSection, save, setSwitch } from './helpers.js';

const s = await launch(process.argv[2], { tag: 'admin-web-usage', out: SHOTS });
const { page } = s;

// A search service that answers like SearXNG's JSON API, on an ephemeral local port.
const queries = [];
const searx = http.createServer((req, res) => {
  const u = new URL(req.url, 'http://x');
  queries.push(u.searchParams.get('q'));
  res.writeHead(200, { 'Content-Type': 'application/json' });
  res.end(
    JSON.stringify({
      query: u.searchParams.get('q'),
      results: [
        { url: 'https://example.org/atrium', title: 'Atrium on Example', content: 'All about the atrium.' },
        { url: 'https://example.net/hall', title: 'Halls and atria', content: 'Open courts.' },
      ],
    }),
  );
});
await new Promise((r) => searx.listen(0, '127.0.0.1', r));
const SEARX = `http://127.0.0.1:${searx.address().port}/search`;

try {
  const seed = await seeder(s.BASE);
  await seed.shareModels(['mock']);
  await signIn(s);

  await s.step('web search: a provider tried before saving finds results', async () => {
    await openSection(s, 'web');
    await choose(s, 'as-web-search-engine', 'searxng');
    await fill(s, 'as-web-search-providers-searxng-queryurl', SEARX);
    await fill(s, 'as-web-try-query', 'atrium');
    await click(s, '[data-testid="as-web-try-run"]');
    await waitFor(() => page.$eval('[data-testid="as-web-try-result"]', (r) => /2 results/.test(r.innerText)).catch(() => false), { what: 'test results' });
    if (!queries.includes('atrium')) throw new Error('the stub was not asked');
    if ((await seed.call('GET', '/api/v1/admin/settings/web-search')).engine !== null) throw new Error('the test saved something');
    await shots(s, SHOTS, 'admin-settings-web-search');
  });

  await s.step('web search on: saved, with a domain filter; a bad host name is caught', async () => {
    await openSection(s, 'web');
    await setSwitch(s, '[data-testid="as-web-search"]', 'Web search', true);
    await choose(s, 'as-web-search-engine', 'searxng');
    await fill(s, 'as-web-search-providers-searxng-queryurl', SEARX);
    await fill(s, 'as-web-search-domainfilter', 'wikipedia.org, !pinterest.com, http://bad');
    await click(s, '[data-testid="as-web-search-save"]');
    await waitFor(async () => /Not a host name/.test((await fieldError(s, 'as-web-search-domainfilter')) || ''), { what: 'bad host' });
    await fill(s, 'as-web-search-domainfilter', 'wikipedia.org, !pinterest.com');
    await fill(s, 'as-web-search-resultcount', '8');
    await save(s, 'web-search');
    const w = await seed.call('GET', '/api/v1/admin/settings/web-search');
    if (!w.enabled || w.engine !== 'searxng' || w.resultCount !== 8 || JSON.stringify(w.domainFilter) !== '["wikipedia.org","!pinterest.com"]') throw new Error(JSON.stringify(w));
    if (!(await (await fetch(`${s.BASE}/api/v1/instance`)).json()).features.web_search) throw new Error('web_search off');
    await axe(s, 'web search');
    await noSidewaysScroll(s, 'web search');
  });

  await s.step('page loading: limits saved', async () => {
    await fill(s, 'as-web-loader-maxchars', '50000');
    await fill(s, 'as-web-loader-timeoutseconds', '15');
    await save(s, 'web-loader');
    const l = await seed.call('GET', '/api/v1/admin/settings/web-loader');
    if (l.maxChars !== 50000 || l.timeoutSeconds !== 15) throw new Error(JSON.stringify(l));
  });

  await s.step('usage: the last 30 days, a CSV export, and prices for cost estimates', async () => {
    await seed.chat({ title: 'Usage', message: 'Count something' });
    await openSection(s, 'usage');
    await page.waitForSelector('[data-testid="as-usage"] dl');
    const href = await page.$eval('[data-testid="as-usage-export"]', (a) => a.href);
    const csv = await page.evaluate(async (u) => {
      const r = await fetch(u);
      return { status: r.status, type: r.headers.get('content-type'), text: (await r.text()).slice(0, 200) };
    }, href);
    if (csv.status !== 200 || !/csv/.test(csv.type)) throw new Error(JSON.stringify(csv));
    await choose(s, 'as-usage-by', 'user');
    await click(s, '[data-testid="as-price-add"]');
    await fill(s, 'as-price-0-model', 'mock*');
    await fill(s, 'as-price-0-inputPerMillion', '1.5');
    await fill(s, 'as-price-0-outputPerMillion', '6');
    await fill(s, 'as-telemetry-currency', 'EUR');
    await setSwitch(s, '[data-testid="as-telemetry-recording"]', 'Show them the cost too', true);
    await save(s, 'telemetry');
    const t = await seed.call('GET', '/api/v1/admin/settings/telemetry');
    if (t.currency !== 'EUR' || !t.showCostToUsers || t.prices[0].model !== 'mock*' || t.prices[0].inputPerMillion !== 1.5 || t.prices[0].outputPerMillion !== 6) throw new Error(JSON.stringify(t));
    await shots(s, SHOTS, 'admin-settings-usage');
    await axe(s, 'usage');
    await noSidewaysScroll(s, 'usage');
  });
} catch (e) {
  searx.close();
  await finish(s, e);
}
searx.close();
await finish(s);
