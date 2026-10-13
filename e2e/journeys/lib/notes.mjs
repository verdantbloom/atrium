// Helpers for the notes journey (in lib/, so e2e.sh doesn't run it as a test).
import { finish } from '../../lib.mjs';

/**
 * Finish a run made of several browser sessions (`launch()` each): the first session reports for all of them. The
 * others' steps and problems are copied into it (prefixed with their tag), they are closed, and `finish` prints the
 * summary and exits non-zero if any session failed a step or recorded a problem.
 */
export async function finishAll(sessions, err) {
  const [main, ...others] = sessions.filter(Boolean);
  for (const o of others) {
    main.steps.push(...o.steps.map((x) => ({ ...x, step: `[${o.tag}] ${x.step}` })));
    main.problems.push(...o.problems.map((p) => ({ ...p, step: `[${o.tag}] ${p.step}` })));
    await o.close();
  }
  await finish(main, err);
}
