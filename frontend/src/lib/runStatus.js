/**
 * Pure helpers for the operator run-status surface.
 *
 * Kept free of Svelte and DOM so the stage/elapsed-time derivation can be
 * unit-tested deterministically: the current time is always injected.
 */

export const RUN_STATUS = Object.freeze({
  RUNNING: 'running',
  FAILED: 'failed',
  SUCCEEDED: 'succeeded',
  PAUSED: 'paused',
});

/** Statuses for which the operator can unblock work. */
export const UNBLOCKABLE_STATUSES = Object.freeze([RUN_STATUS.FAILED, RUN_STATUS.PAUSED]);

/**
 * @param {unknown} status
 * @returns {boolean}
 */
export function isUnblockable(status) {
  return UNBLOCKABLE_STATUSES.includes(status);
}

/**
 * @param {unknown} status
 * @returns {boolean}
 */
export function isFailed(status) {
  return status === RUN_STATUS.FAILED;
}

/**
 * Human-readable label for a run status.
 * @param {unknown} status
 * @returns {string}
 */
export function statusLabel(status) {
  switch (status) {
    case RUN_STATUS.RUNNING:
      return 'Running';
    case RUN_STATUS.FAILED:
      return 'Failed';
    case RUN_STATUS.SUCCEEDED:
      return 'Succeeded';
    case RUN_STATUS.PAUSED:
      return 'Paused';
    default:
      return 'Unknown';
  }
}

/**
 * Elapsed time between two instants, formatted compactly.
 * Returns an em dash when the start is missing or the range is invalid,
 * so the row height never changes between states (CLS guard).
 *
 * @param {number|null|undefined} startedAt epoch milliseconds
 * @param {number|null|undefined} endedAt epoch milliseconds; defaults to now
 * @param {number} now epoch milliseconds, injected for determinism
 * @returns {string}
 */
export function formatElapsed(startedAt, endedAt, now) {
  if (typeof startedAt !== 'number' || !Number.isFinite(startedAt)) {
    return '\u2014';
  }
  const end = typeof endedAt === 'number' && Number.isFinite(endedAt) ? endedAt : now;
  if (typeof end !== 'number' || !Number.isFinite(end) || end < startedAt) {
    return '\u2014';
  }
  const totalSeconds = Math.floor((end - startedAt) / 1000);
  if (totalSeconds < 60) {
    return `${totalSeconds}s`;
  }
  const minutes = Math.floor(totalSeconds / 60);
  const seconds = totalSeconds % 60;
  if (minutes < 60) {
    return `${minutes}m ${seconds}s`;
  }
  const hours = Math.floor(minutes / 60);
  const restMinutes = minutes % 60;
  return `${hours}h ${restMinutes}m`;
}

/**
 * Derive the display model for one run.
 *
 * @param {object} run
 * @param {number} now epoch milliseconds, injected for determinism
 * @returns {{id: string, status: string, statusLabel: string, currentStage: string, lastCompletedStage: string, elapsed: string, failed: boolean, unblockable: boolean}}
 */
export function describeRun(run, now) {
  const status = run && run.status ? run.status : 'unknown';
  const stages = Array.isArray(run && run.stages) ? run.stages : [];
  const currentStage = (run && run.currentStage) || (stages.length > 0 ? stages[stages.length - 1] : '\u2014');
  const lastCompletedStage =
    (run && run.lastCompletedStage) || (stages.length > 1 ? stages[stages.length - 2] : '\u2014');
  return {
    id: String((run && run.id) || ''),
    status,
    statusLabel: statusLabel(status),
    currentStage,
    lastCompletedStage,
    elapsed: formatElapsed(run && run.startedAt, run && run.endedAt, now),
    failed: isFailed(status),
    unblockable: isUnblockable(status),
  };
}
