// Channels e2e with the instance feature `channels` off (the default): no Channels tab, the pages answer 404, and the
// app makes no channels request (CHAN-2: every endpoint would answer 403 feature_disabled).
//
//   node e2e/channels/4-off.mjs http://127.0.0.1:22540      (backend without ATRIUM_GENERAL_CHANNELS_ENABLED)
import { finish, launch, signIn, waitFor } from '../lib.mjs';

const base = process.argv[2];
const s = await launch(base, { tag: 'channels-off' });
const { page } = s;
const channelCalls = [];
page.on('request', (r) => {
  if (new URL(r.url()).pathname.startsWith('/api/v1/channels')) channelCalls.push(r.url());
});
let err;
try {
  await s.step('CHAN-2: no Channels tab while the feature is off', async () => {
    await signIn(s);
    await page.waitForSelector('#side-tab-workspace', { visible: true });
    if (await page.$('#side-tab-channels')) throw new Error('the Channels tab should be hidden');
  });

  await s.step('CHAN-2: /channels and a channel page are "not found"', async () => {
    for (const p of ['/channels', '/channels/01a13bb0-3990-7366-aec5-01409629a263']) {
      await s.goto(p);
      await waitFor(async () => /Page not found/.test(await page.$eval('main', (e) => e.textContent).catch(() => '')), { what: `404 at ${p}` });
    }
    if (channelCalls.length) throw new Error(`channels requests: ${channelCalls.join(', ')}`);
  });
} catch (e) {
  err = e;
}
await finish(s, err);
