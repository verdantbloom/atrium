// Shared bits of the foundation suites.
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { waitFor } from '../lib.mjs';

const HERE = path.dirname(fileURLToPath(import.meta.url));
/** Screenshots of the core task: reports/ar-core/ (override with ATRIUM_SHOTS). */
export const SHOTS = process.env.ATRIUM_SHOTS || path.resolve(HERE, '../../reports/ar-core');

/** The text of the main area matches `re`. */
export const mainText = (s, re, page = s.page) =>
  page.evaluate((src, flags) => new RegExp(src, flags).test(document.querySelector('#main')?.innerText || ''), re.source, re.flags);

export const expectMain = (s, re, timeout = 15000, page = s.page) => waitFor(() => mainText(s, re, page), { what: `main text ${re}`, timeout });

/** The status bar's realtime state ("Connected", "Connecting…", "Offline"). */
export const socketStatus = (s, page = s.page) => page.$eval('[data-testid="socket-status"]', (e) => e.textContent.trim()).catch(() => null);

export const waitConnected = (s, page = s.page, timeout = 20000) =>
  waitFor(async () => (await socketStatus(s, page)) === 'Connected', { what: 'realtime Connected', timeout });

/** The text of the last assistant message and its status (`streaming`, `completed`, `cancelled`, ...). */
export const lastReply = (page) =>
  page.evaluate(() => {
    const all = document.querySelectorAll('[data-testid="message-assistant"]');
    const el = all[all.length - 1];
    if (!el) return null;
    // The default message view's text, or the message-render feature's body when that feature is mounted.
    const body = el.querySelector('[data-testid="message-text"]') || el.querySelector('[data-testid="message-render"]');
    return { status: el.dataset.status, text: (body?.textContent || '').trim(), count: all.length };
  });
