/**
 * Pure helpers for the operator run-status surface.
 *
 * Kept free of Svelte/DOM so the logic is unit-testable and deterministic:
 * elapsed time is computed from an injected `now` value, never from
 * Date.now() inside the helper itself.
 */

export const RUN_STATUS = Object.freeze({
  RUNNING: 'RUNNING',
  FAILED: 'FAILED',
  SUCCEEDED: 'SUCCEEDED',
  PENDING: 'PENDING',
  CANCELLED: 'CANCELLED'
});

/**
 * Classify a run status into a visual tone used by the panel.
 * Failures must be visually distinct from every other state.
 *
 * @param {string} status
 * @returns {'danger'|'success'|'active'|'neutral'}
 */
export function statusTone(status) {
  switch (status) {
    case RUN_STATUS.FAILED:
      return 'danger';
    case RUN_STATUS.SUCCEEDED:
      return 'success';
    case RUN_STATUS.RUNNING:
      return 'active';
    default:
      return 'neutral';
  }
}

/**
 * Whether a run can be retried by the operator.
 *
 * @param {string} status
 * @returns {boolean}
 */
export function isRetryable(status) {
  return status === RUN_STATUS.FAILED;
}

/**
 * Whether a run can be resumed by the operator.
 *
 * @param {string} status
 * @returns {boolean}
 */
export function isResumable(status) {
  return status === RUN_STATUS.FAILED || status === RUN_STATUS.CANCELLED;
}

/**
 * Format an elapsed duration in milliseconds as a compact human string.
 * Deterministic: depends only on its arguments.
 *
 * @param {number} elapsedMs
 * @returns {string}
 */
export function formatElapsed(elapsedMs) {
  if (!Number.isFinite(elapsedMs) || elapsedMs < 0) {
    return '0s';
  }
  const totalSeconds = Math.floor(elapsedMs / 1000);
  const hours = Math.floor(totalSeconds / 3600);
  const minutes = Math.floor((totalSeconds % 3600) / 60);
  const seconds = totalSeconds % 60;
  if (hours > 0) {
    return `${hours}h ${minutes}m`;
  }
  if (minutes > 0) {
    return `${minutes}m ${seconds}s`;
  }
  return `${seconds}s`;
}

/**
 * Compute elapsed time for a run given an injected clock value.
 *
 * @param {{startedAt?: string|number|Date|null, finishedAt?: string|number|Date|null}} run
 * @param {number} nowMs injected current time in epoch milliseconds
 * @returns {number} elapsed milliseconds, never negative
 */
export function elapsedMsFor(run, nowMs) {
  if (!run || run.startedAt == null) {
    return 0;
  }
  const start = toEpochMs(run.startedAt);
  if (start == null) {
    return 0;
  }
  const end = run.finishedAt != null ? toEpochMs(run.finishedAt) : nowMs;
  if (end == null) {
    return 0;
  }
  return Math.max(0, end - start);
}

/**
 * @param {string|number|Date} value
 * @returns {number|null}
 */
function toEpochMs(value) {
  if (value instanceof Date) {
    const t = value.getTime();
    return Number.isFinite(t) ? t : null;
  }
  if (typeof value === 'number') {
    return Number.isFinite(value) ? value : null;
  }
  if (typeof value === 'string') {
    const t = Date.parse(value);
    return Number.isFinite(t) ? t : null;
  }
  return null;
}
