// Admin › Settings › Webhooks on Atrium API v1 with a local receiver: create (the signing secret shown once),
// events, test deliveries and their signature, real events, a failing receiver and retries, delivery details,
// turning off, a new secret (two signatures for a while), removal.
//
//   node e2e/admin-settings/7-webhooks.mjs http://127.0.0.1:22460
import crypto from 'node:crypto';
import http from 'node:http';
import { axe, finish, launch, noSidewaysScroll, seeder, shots, signIn, sleep, waitFor } from '../lib.mjs';
import { SHOTS, choose, click, confirm, count, expectToast, fill, gone, openSection, setSwitch } from './helpers.js';

const s = await launch(process.argv[2], { tag: 'admin-webhooks', out: SHOTS });
const { page } = s;

// The receiver: /ok answers 200, /fail answers 500. Every request is kept with its headers and body.
const received = [];
const receiver = http.createServer((req, res) => {
  let body = '';
  req.on('data', (c) => (body += c));
  req.on('end', () => {
    received.push({ path: req.url, headers: req.headers, body, json: JSON.parse(body || 'null') });
    res.writeHead(req.url.startsWith('/fail') ? 500 : 200, { 'Content-Type': 'text/plain' });
    res.end(req.url.startsWith('/fail') ? 'receiver is down' : 'thanks');
  });
});
await new Promise((r) => receiver.listen(0, '127.0.0.1', r));
const RX = `http://127.0.0.1:${receiver.address().port}`;

/** Standard Webhooks: every `v1,<sig>` of the header that matches one of `secrets`. */
function validSignatures(r, secrets) {
  const id = r.headers['webhook-id'];
  const ts = r.headers['webhook-timestamp'];
  const sigs = (r.headers['webhook-signature'] || '').split(' ').map((x) => x.replace(/^v1,/, ''));
  return secrets.map((sec) => crypto.createHmac('sha256', Buffer.from(sec.slice('whsec_'.length), 'base64')).update(`${id}.${ts}.${r.body}`).digest('base64')).filter((sig) => sigs.includes(sig));
}

const row = (url) => `[data-testid="as-webhook"][data-url="${url}"]`;

try {
  const seed = await seeder(s.BASE);
  let secret;
  await signIn(s);

  await s.step('ADMIN-19 / ADMIN-20 add a webhook for user events: the secret is shown once', async () => {
    await openSection(s, 'webhooks');
    await click(s, '[data-testid="as-webhook-add"]');
    await page.waitForSelector('[data-testid="as-webhook-dialog"]', { visible: true });
    await fill(s, 'as-webhook-name', 'Directory');
    await fill(s, 'as-webhook-url', `${RX}/ok`);
    // no event at all is refused
    await page.$eval('[data-testid="as-webhook-events"] input[data-pattern="*"]', (c) => c.click());
    await click(s, '[data-testid="as-webhook-save"]');
    await waitFor(() => page.$eval('[data-testid="as-webhook-dialog"]', (d) => /at least one event/.test(d.innerText)), { what: 'events needed' });
    await page.$eval('[data-testid="as-webhook-events"] input[data-pattern="user.*"]', (c) => c.click());
    await sleep(500);
    await axe(s, 'webhook dialog');
    await page.screenshot({ path: `${SHOTS}/admin-settings-webhook-dialog-1440.png` });
    await click(s, '[data-testid="as-webhook-save"]');
    await page.waitForSelector('[data-testid="as-webhook-secret"]', { visible: true });
    secret = await page.$eval('[data-testid="as-webhook-secret-value"]', (c) => c.textContent);
    if (!/^whsec_/.test(secret)) throw new Error(`secret ${secret}`);
    await click(s, '[data-testid="as-webhook-secret-done"]');
    await gone(s, '[data-testid="as-webhook-secret"]');
    await page.waitForSelector(row(`${RX}/ok`));
    const list = await seed.call('GET', '/api/v1/admin/webhooks');
    if (list.items[0].secret !== null || JSON.stringify(list.items[0].events) !== '["user.*"]') throw new Error(JSON.stringify(list.items[0]));
  });

  await s.step('ADMIN-30 / ADMIN-23 a test delivery: delivered, listed, signed with the secret', async () => {
    await click(s, `${row(`${RX}/ok`)} [data-testid="as-webhook-test"]`);
    await expectToast(s, /Test delivered \(200/);
    const r = await waitFor(() => received.find((x) => x.json?.type === 'webhook.test'), { what: 'test received' });
    if (r.headers['webhook-id'] !== r.json.id) throw new Error('webhook-id differs from the body id');
    if (validSignatures(r, [secret]).length !== 1) throw new Error(`bad signature ${r.headers['webhook-signature']}`);
    await page.waitForSelector('[data-testid="as-deliveries"] [data-testid="as-delivery"][data-event="webhook.test"]');
    const w = (await seed.call('GET', '/api/v1/admin/webhooks')).items[0];
    if (w.consecutiveFailures !== 0) throw new Error('test changed the failure count');
  });

  await s.step('ADMIN-22 / ADMIN-28 a new account is delivered; the details show what was sent and the answer', async () => {
    const u = await seed.user({ name: 'Webhook Wendy' });
    const r = await waitFor(() => received.find((x) => x.json?.type === 'user.created' && x.json.data.user.email === u.email), { what: 'user.created' });
    if (!r.json.id || !r.json.createdAt) throw new Error('envelope');
    await waitFor(async () => {
      await page.click('[data-testid="as-deliveries"] button[aria-label="Refresh deliveries"]');
      await sleep(400);
      return page.$('[data-testid="as-delivery"][data-event="user.created"][data-status="succeeded"]');
    }, { what: 'listed as succeeded' });
    await click(s, '[data-testid="as-delivery"][data-event="user.created"] [data-testid="as-delivery-open"]');
    await page.waitForSelector('[data-testid="as-delivery-detail"]', { visible: true });
    const payload = await page.$eval('[data-testid="as-delivery-payload"]', (p) => p.textContent);
    if (!payload.includes(u.email)) throw new Error('payload without the email');
    const answer = await page.$eval('[data-testid="as-delivery-response"]', (p) => p.textContent);
    if (answer !== 'thanks') throw new Error(`response excerpt ${answer}`);
    await sleep(500);
    await axe(s, 'delivery detail');
    await page.keyboard.press('Escape');
    await gone(s, '[data-testid="as-delivery-detail"]');
    await shots(s, SHOTS, 'admin-settings-webhooks');
    await axe(s, 'webhooks');
    await noSidewaysScroll(s, 'webhooks');
  });

  await s.step('ADMIN-25 a receiver that fails: the delivery is retried, and can\'t be sent again meanwhile', async () => {
    await openSection(s, 'webhooks');
    await click(s, '[data-testid="as-webhook-add"]');
    await fill(s, 'as-webhook-url', `${RX}/fail`);
    await click(s, '[data-testid="as-webhook-save"]');
    await click(s, '[data-testid="as-webhook-secret-done"]');
    await page.waitForSelector(row(`${RX}/fail`));
    await seed.user({ name: 'Failing Fred' });
    await waitFor(() => received.find((x) => x.path === '/fail' && x.json?.type === 'user.created'), { what: 'failing receiver called' });
    await click(s, `${row(`${RX}/fail`)} [data-testid="as-webhook-deliveries"]`);
    const sel = `${row(`${RX}/fail`)} [data-testid="as-delivery"][data-event="user.created"]`;
    await waitFor(async () => {
      await page.click(`${row(`${RX}/fail`)} button[aria-label="Refresh deliveries"]`);
      await sleep(400);
      return page.$eval(sel, (d) => d.dataset.status === 'retrying' && /1 attempt/.test(d.innerText) && /next try/.test(d.innerText)).catch(() => false);
    }, { what: 'retrying, 1 attempt, next try' });
    await click(s, `${sel} [data-testid="as-delivery-open"]`);
    await page.waitForSelector('[data-testid="as-delivery-detail"]', { visible: true });
    if (!(await page.$eval('[data-testid="as-delivery-redeliver"]', (b) => b.disabled))) throw new Error('redeliver enabled while retrying');
    await page.keyboard.press('Escape');
    await gone(s, '[data-testid="as-delivery-detail"]');
    await choose(s, (await page.$eval(`${row(`${RX}/fail`)} select`, (e) => e.id)), 'failed');
    await waitFor(async () => (await count(s, `${row(`${RX}/fail`)} [data-testid="as-delivery"]`)) === 0, { what: 'no failed one yet' });
  });

  await s.step('ADMIN-31 a new signing secret: deliveries carry the new and the old signature', async () => {
    await click(s, `${row(`${RX}/ok`)} [data-testid="as-webhook-rotate"]`);
    await confirm(s);
    await page.waitForSelector('[data-testid="as-webhook-secret"]', { visible: true });
    const fresh = await page.$eval('[data-testid="as-webhook-secret-value"]', (c) => c.textContent);
    await click(s, '[data-testid="as-webhook-secret-done"]');
    const before = received.length;
    await click(s, `${row(`${RX}/ok`)} [data-testid="as-webhook-test"]`);
    const r = await waitFor(() => received.slice(before).find((x) => x.json?.type === 'webhook.test' && x.path === '/ok'), { what: 'second test' });
    if (validSignatures(r, [fresh, secret]).length !== 2) throw new Error(`signatures ${r.headers['webhook-signature']}`);
  });

  await s.step('edit, turn off and remove a webhook', async () => {
    await click(s, `${row(`${RX}/ok`)} [data-testid="as-webhook-edit"]`);
    await page.waitForSelector('[data-testid="as-webhook-dialog"]', { visible: true });
    await page.$eval('[data-testid="as-webhook-events"] input[data-pattern="config.updated"]', (c) => c.click());
    await click(s, '[data-testid="as-webhook-save"]');
    await gone(s, '[data-testid="as-webhook-dialog"]');
    await waitFor(async () => JSON.stringify((await seed.call('GET', '/api/v1/admin/webhooks')).items.find((w) => w.url === `${RX}/ok`).events) === '["user.*","config.updated"]', { what: 'events saved' });
    await setSwitch(s, row(`${RX}/ok`), 'Directory on', false);
    await waitFor(async () => !(await seed.call('GET', '/api/v1/admin/webhooks')).items.find((w) => w.url === `${RX}/ok`).enabled, { what: 'off' });
    await click(s, `${row(`${RX}/fail`)} [data-testid="as-webhook-remove"]`);
    await confirm(s);
    await gone(s, row(`${RX}/fail`));
  });
} catch (e) {
  receiver.close();
  await finish(s, e);
}
receiver.close();
await finish(s);
