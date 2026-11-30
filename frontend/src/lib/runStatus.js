// Pure, DOM-free derivations for the operator run-status surface.
// Kept separate from the Svelte component so behaviour is unit-testable and
// deterministic: the clock is injected rather than read from Date.now().

/**
 * @typedef {Object} RunStage
 * @property {string} name
 * @property {'pending'|'running'|'succeeded'|'failed'|'skipped'} status
 * @property {string|null} [startedAt] ISO-8601 timestamp
 * @property {string|null} [finishedAt] ISO-8601 timestamp
 */

/**
 * @typedef {Object} Run
 * @property {string} id
 * @property {'running'|'failed'|'succeeded'|'queued'} status
 * @property {string|null} [startedAt] ISO-8601 timestamp
 * @property {string|null} [finishedAt] ISO-8601 timestamp
 * @property {RunStage[]} stages
 */

const TERMINAL_RUN_STATUSES = new Set(['failed', 'succeeded']);

/**
 * Returns the stage currently in progress, or the last stage that ran.
 * @param {Run} run
 * @returns {RunStage|null}
 */
export function currentStage(run) {
  if (!run || !Array.isArray(run.stages) || run.stages.length === 0) {
    return null;
  }
  const running = run.stages.find((stage) => stage.status === 'running');
  if (running) {
    return running;
  }
  const failed = run.stages.find((stage) => stage.status === 'failed');
  if (failed) {
    return failed;
  }
  for (let i = run.stages.length - 1; i >= 0; i -= 1) {
    if (run.stages[i].status !== 'pending') {
      return run.stages[i];
    }
  }
  return run.stages[0];
}

/**
 * Returns the most recent stage that finished successfully, or null.
 * @param {Run} run
 * @returns {RunStage|null}
 */
export function lastCompletedStage(run) {
  if (!run || !Array.isArray(run.stages)) {
    return null;
  }
  for (let i = run.stages.length - 1; i >= 0; i -= 1) {
    if (run.stages[i].status === 'succeeded') {
      return run.stages[i];
    }
  }
  return null;
}

/**
 * Elapsed milliseconds between the run's start and its end (or `now` while
 * still running). Returns null when the run has not started.
 * @param {Run} run
 * @param {number} now epoch milliseconds (injected for determinism)
 * @returns {number|null}
 */
export function elapsedMs(run, now) {
  if (!run || !run.startedAt) {
    return null;
  }
  const start = Date.parse(run.startedAt);
  if (Number.isNaN(start)) {
    return null;
  }
  const end = run.finishedAt ? Date.parse(run.finishedAt) : now;
  if (Number.isNaN(end)) {
    return null;
  }
  return Math.max(0, end - start);
}

/**
 * Human-readable elapsed time, e.g. "1m 05s" or "12s".
 * @param {number|null} ms
 * @returns {string}
 */
export function formatElapsed(ms) {
  if (ms === null || ms === undefined || Number.isNaN(ms)) {
    return '\u2014';
  }
  const totalSeconds = Math.floor(ms / 1000);
  const hours = Math.floor(totalSeconds / 3600);
  const minutes = Math.floor((totalSeconds % 3600) / 60);
  const seconds = totalSeconds % 60;
  if (hours > 0) {
    return `${hours}h ${String(minutes).padStart(2, '0')}m`;
  }
  if (minutes > 0) {
    return `${minutes}m ${String(seconds).padStart(2, '0')}s`;
  }
  return `${seconds}s`;
}

/**
 * True when the run has failed and can be retried by the operator.
 * @param {Run} run
 * @returns {boolean}
 */
export function isRetryable(run) {
  return Boolean(run) && run.status === 'failed';
}

/**
 * True when the run has reached a terminal state.
 * @param {Run} run
 * @returns {boolean}
 */
export function isTerminal(run) {
  return Boolean(run) && TERMINAL_RUN_STATUSES.has(run.status);
}

/**
 * Sort runs so failures surface first, then running, then the rest, each
 * group ordered by most recent start.
 * @param {Run[]} runs
 * @returns {Run[]}
 */
export function sortRunsForOperator(runs) {
  const weight = { failed: 0, running: 1, queued: 2, succeeded: 3 };
  return [...(runs || [])].sort((a, b) => {
    const wa = weight[a.status] ?? 9;
    const wb = weight[b.status] ?? 9;
    if (wa !== wb) {
      return wa - wb;
    }
    const ta = a.startedAt ? Date.parse(a.startedAt) : 0;
    const tb = b.startedAt ? Date.parse(b.startedAt) : 0;
    return tb - ta;
  });
}
