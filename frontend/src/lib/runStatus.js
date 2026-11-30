/**
 * Pure helpers for the operator run-status surface.
 * Kept side-effect free so they can be unit-tested without a DOM.
 */

const TERMINAL_FAILURE = new Set(['FAILED', 'FAILURE', 'ERROR', 'ABORTED']);
const TERMINAL_SUCCESS = new Set(['SUCCEEDED', 'SUCCESS', 'COMPLETED', 'DONE']);

export function isFailed(run) {
  if (!run) return false;
  const status = String(run.status ?? '').toUpperCase();
  return TERMINAL_FAILURE.has(status);
}

export function isSucceeded(run) {
  if (!run) return false;
  const status = String(run.status ?? '').toUpperCase();
  return TERMINAL_SUCCESS.has(status);
}

/**
 * Elapsed time in milliseconds between start and end (or now).
 * @param {object} run
 * @param {number} [nowMs] injectable clock for deterministic tests
 */
export function elapsedMs(run, nowMs = Date.now()) {
  if (!run || !run.startedAt) return 0;
  const start = Date.parse(run.startedAt);
  if (Number.isNaN(start)) return 0;
  const endRaw = run.finishedAt ?? run.endedAt;
  const end = endRaw ? Date.parse(endRaw) : nowMs;
  if (Number.isNaN(end)) return 0;
  return Math.max(0, end - start);
}

/**
 * Human-readable duration, e.g. "1m 05s".
 * @param {number} ms
 */
export function formatDuration(ms) {
  const totalSeconds = Math.floor(Math.max(0, ms) / 1000);
  const hours = Math.floor(totalSeconds / 3600);
  const minutes = Math.floor((totalSeconds % 3600) / 60);
  const seconds = totalSeconds % 60;
  if (hours > 0) return `${hours}h ${String(minutes).padStart(2, '0')}m`;
  if (minutes > 0) return `${minutes}m ${String(seconds).padStart(2, '0')}s`;
  return `${seconds}s`;
}

/**
 * Last completed stage from the run's stage list, if any.
 * @param {object} run
 */
export function lastCompletedStage(run) {
  if (!run || !Array.isArray(run.stages)) return null;
  for (let i = run.stages.length - 1; i >= 0; i -= 1) {
    const stage = run.stages[i];
    const status = String(stage?.status ?? '').toUpperCase();
    if (status === 'SUCCEEDED' || status === 'SUCCESS' || status === 'COMPLETED') {
      return stage;
    }
  }
  return null;
}

/**
 * Current stage: the first non-terminal stage, else the last stage.
 * @param {object} run
 */
export function currentStage(run) {
  if (!run || !Array.isArray(run.stages) || run.stages.length === 0) return null;
  for (const stage of run.stages) {
    const status = String(stage?.status ?? '').toUpperCase();
    if (status !== 'SUCCEEDED' && status !== 'SUCCESS' && status !== 'COMPLETED' && status !== 'SKIPPED') {
      return stage;
    }
  }
  return run.stages[run.stages.length - 1];
}
