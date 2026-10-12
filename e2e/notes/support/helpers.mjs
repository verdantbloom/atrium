// Helpers shared by the notes e2e files (in a subfolder so e2e.sh doesn't run it as a test).
import { sleep, waitFor } from '../../lib.mjs';


/** The note id of an editor path (`/notes/<id>`). */
export const noteIdFromPath = (p) => p.split('/')[2];

/** The editor's text (CodeMirror lines joined with newlines). */
export const editorText = (page) =>
  page
    .$$eval('[data-testid="notes-editor-content"] .cm-line', (els) =>
      els
        .map((e) => {
          // Other people's carets (with their names) are widgets inside the line: not part of the text.
          const c = e.cloneNode(true);
          c.querySelectorAll('.cm-ySelectionCaret, .cm-widgetBuffer').forEach((w) => w.remove());
          return c.textContent.replace(/\u2060/g, '');
        })
        .join('\n'),
    )
    .catch(() => '');

/**
 * Type into the editor at the end of the text (or at the caret with `focus: false`). The text is inserted as typed
 * input (CDP insertText), so markdown's Enter handling (continuing lists and quotes) doesn't change what lands.
 */
export async function typeInEditor(page, text, { focus = true } = {}) {
  if (focus) {
    await page.click('[data-testid="notes-editor-content"]');
    await page.keyboard.down('Control');
    await page.keyboard.press('End');
    await page.keyboard.up('Control');
  }
  for (const chunk of text.match(/.{1,12}/gs) || []) {
    await page.keyboard.sendCharacter(chunk);
    await sleep(15);
  }
}

/** Wait until the save indicator says "Saved". */
export const waitSaved = (page, timeout = 15000) =>
  waitFor(() => page.$eval('[data-testid="notes-save-state"]', (e) => e.dataset.state === 'saved').catch(() => false), {
    timeout,
    what: 'saved',
  });

/** Click a menu item once its menu is open. */
export async function clickMenuItem(page, testId) {
  const item = await page.waitForSelector(`[data-testid="${testId}"]`, { visible: true });
  await sleep(100);
  await item.click();
}

/** Open a note's editor and wait for the live session. */
export async function openNote(s, id) {
  await s.goto(`/notes/${id}`, { waitFor: '[data-testid="notes-editor-page"]' });
  await s.page.waitForSelector('[data-testid="notes-editor-content"]', { visible: true });
  await waitFor(
    () => s.page.$eval('[data-testid="notes-save-state"]', (e) => ['saved', 'readonly'].includes(e.dataset.state)).catch(() => false),
    { what: 'note session joined' },
  );
}

/** Open the composer's "Attach a note" picker (the composer may re-render once the chat page settles: retry). */
export async function openAttachPicker(page) {
  await waitFor(
    async () => {
      if (await page.$('[data-testid="notes-attach-panel"]')) return true;
      await page.click('[data-testid="notes-attach-btn"]');
      await sleep(400);
      return !!(await page.$('[data-testid="notes-attach-panel"]'));
    },
    { timeout: 10000, interval: 200, what: 'attach picker' },
  );
  await page.waitForSelector('#notes-attach-search', { visible: true });
}

/** Wait until the editor's text equals `expected`; the error shows the last text seen. */
export async function waitText(page, expected, what) {
  let last = '';
  try {
    await waitFor(
      async () => {
        last = await editorText(page);
        return last === expected;
      },
      { what },
    );
  } catch {
    throw new Error(`timeout waiting for ${what}: ${JSON.stringify(last)} != ${JSON.stringify(expected)}`);
  }
}
