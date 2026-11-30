/**
 * Pure helpers for the operator run status surface.
 *
 * Everything here is deterministic: the clock is injected, never read from
 * Date.now() inside a tested path, so unit tests can pin time.
 */

/** Terminal run states that can no longer be retried or resumed. */
export const TERMINAL_STATES = Object.freeze(['SUCCEEDED', 'CANCELLED']);

/** States from which the operator may retry the failed stage. */
export const RETRYABLE_STATES = Object.freeze(['FAILED']);

/** States from which the operator may resume a paused run. */
export const RESUMABLE_STATES = Object.freeze(['PAUSED', 'BLOCKED']);

/**
 * Format a duration in milliseconds as a compact human string.
 *
 * @param {number} ms elapsed milliseconds (must be finite and >= 0)
 * @returns {string} e.g. "0s", "45s", "3m 12s", "2h 05m"
 */
export function formatElapsed(ms) {
  if (!Number.isFinite(ms) || ms < 0) {
    return '—';
  }
  const totalSeconds = Math.floor(ms / 1000);
  if (totalSeconds < 60) {
    return `${totalSeconds}s`;
  }
  const totalMinutes = Math.floor(totalSeconds / 60);
  if (totalMinutes < 60) {
    const seconds = totalSeconds % 60;
    return `${totalMinutes}m ${String(seconds).padStart(2, '0')}s`;
  }
  const hours = Math.floor(totalMinutes / 60);
  const minutes = totalMinutes % 60;
  return `${hours}h ${String(minutes).padStart(2, '0')}m`;
}

/**
 * Compute elapsed time for a run given an injected clock.
 *
 * @param {{startedAt?: string|null, finishedAt?: string|null}} run
 * @param {number} nowMs current time in epoch milliseconds (injected)
 * @returns {number} elapsed milliseconds, or NaN when the run has no start
 */
export function elapsedMs(run, nowMs) {
  if (!run || !run.startedAt) {
    return Number.NaN;
  }
  const start = Date.parse(run.startedAt);
  if (Number.isNaN(start)) {
    return Number.NaN;
  }
  const end = run.finishedAt ? Date.parse(run.finishedAt) : nowMs;
  if (Number.isNaN(end)) {
    return Number.NaN;
  }
  return Math.max(0, end - start);
}

/**
 * Derive the last completed stage from the ordered stage list.
 *
 * @param {Array<{name: string, status: string}>} stages
 * @returns {string|null}
 */
export function lastCompletedStage(stages) {
  if (!Array.isArray(stages)) {
    return null;
  }
  let last = null;
  for (const stage of stages) {
    if (stage && stage.status === 'SUCCEEDED') {
      last = stage.name;
    }
  }
  return last;
}

/**
 * Derive the current (in-flight or failed) stage from the ordered stage list.
 *
 * @param {Array<{name: string, status: string}>} stages
 * @returns {string|null}
 */
export function currentStage(stages) {
  if (!Array.isArray(stages)) {
    return null;
  }
  for (const stage of stages) {
    if (stage && (stage.status === 'RUNNING' || stage.status === 'FAILED')) {
      return stage.name;
    }
  }
  return null;
}

/**
 * Whether the operator may retry this run.
 *
 * @param {{status?: string}} run
 * @returns {boolean}
 */
export function canRetry(run) {
  return Boolean(run && RETRYABLE_STATES.includes(run.status));
}

/**
 * Whether the operator may resume this run.
 *
 * @param {{status?: string}} run
 * @returns {boolean}
 */
export function canResume(run) {
  return Boolean(run && RESUMABLE_STATES.includes(run.status));
}

/**
 * Whether the run is in a terminal state.
 *
 * @param {{status?: string}} run
 * @returns {boolean}
 */
export function isTerminal(run) {
  return Boolean(run && TERMINAL_STATES.includes(run.status));
}

/**
 * Human label for a run status, used in the status pill.
 *
 * @param {string} status
 * @returns {string}
 */
export function statusLabel(status) {
  switch (status) {
    case 'RUNNING':
      return 'Running';
    case 'FAILED':
      return 'Failed';
    case 'PAUSED':
      return 'Paused';
    case 'BLOCKED':
      return 'Blocked';
    case 'SUCCEEDED':
      return 'Succeeded';
    case 'CANCELLED':
      return 'Cancelled';
    default:
      return 'Unknown';
  }
}
