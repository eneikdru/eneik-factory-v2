/**
 * Pure helpers for the operator run-status surface.
 *
 * Kept framework-free so the logic is unit-testable without a DOM and so
 * elapsed-time computation can be driven by an injectable clock (tests must
 * be reproducible; see task boundary on nondeterministic time sources).
 */

/** Terminal-ish run states the operator surface distinguishes. */
export const RUN_STATES = Object.freeze({
  RUNNING: 'running',
  FAILED: 'failed',
  SUCCEEDED: 'succeeded',
  PAUSED: 'paused'
});

/**
 * Format a millisecond duration as a compact human string.
 * Negative or non-finite inputs collapse to '0s' rather than throwing, so a
 * clock skew between server and client never breaks rendering.
 *
 * @param {number} ms
 * @returns {string}
 */
export function formatElapsed(ms) {
  if (!Number.isFinite(ms) || ms <= 0) return '0s';
  const totalSeconds = Math.floor(ms / 1000);
  const hours = Math.floor(totalSeconds / 3600);
  const minutes = Math.floor((totalSeconds % 3600) / 60);
  const seconds = totalSeconds % 60;
  if (hours > 0) return `${hours}h ${minutes}m`;
  if (minutes > 0) return `${minutes}m ${seconds}s`;
  return `${seconds}s`;
}

/**
 * Elapsed time for a run, measured from its start to either its end (if
 * finished) or `now`. `now` is injected so tests can pin it.
 *
 * @param {{startedAt: number, finishedAt?: number|null}} run
 * @param {number} now
 * @returns {number} milliseconds elapsed, never negative
 */
export function elapsedMs(run, now) {
  if (!run || !Number.isFinite(run.startedAt)) return 0;
  const end = Number.isFinite(run.finishedAt) ? run.finishedAt : now;
  return Math.max(0, end - run.startedAt);
}

/**
 * Whether a run is in a state the operator can act on.
 *
 * @param {string} state
 * @returns {boolean}
 */
export function isActionable(state) {
  return state === RUN_STATES.FAILED || state === RUN_STATES.PAUSED;
}

/**
 * The action label appropriate for a run's state, or null if none applies.
 * Failed runs are retried; paused runs are resumed.
 *
 * @param {string} state
 * @returns {'retry'|'resume'|null}
 */
export function actionFor(state) {
  if (state === RUN_STATES.FAILED) return 'retry';
  if (state === RUN_STATES.PAUSED) return 'resume';
  return null;
}

/**
 * Sort runs so failures surface first, then running, then the rest, each
 * group ordered by most recent start. Returns a new array; input untouched.
 *
 * @param {Array<{state: string, startedAt: number}>} runs
 * @returns {Array}
 */
export function sortRuns(runs) {
  const rank = { failed: 0, running: 1, paused: 2, succeeded: 3 };
  return [...runs].sort((a, b) => {
    const ra = rank[a.state] ?? 4;
    const rb = rank[b.state] ?? 4;
    if (ra !== rb) return ra - rb;
    return (b.startedAt ?? 0) - (a.startedAt ?? 0);
  });
}
