// Pure formatting helpers for the run-status surface.
// Kept pure and injectable so tests can supply a fixed `now` and stay reproducible.

/**
 * Format elapsed milliseconds as a compact human duration.
 * @param {number} ms
 * @returns {string}
 */
export function formatElapsed(ms) {
  if (!Number.isFinite(ms) || ms < 0) return '0s';
  const totalSeconds = Math.floor(ms / 1000);
  const hours = Math.floor(totalSeconds / 3600);
  const minutes = Math.floor((totalSeconds % 3600) / 60);
  const seconds = totalSeconds % 60;
  if (hours > 0) return `${hours}h ${minutes}m`;
  if (minutes > 0) return `${minutes}m ${seconds}s`;
  return `${seconds}s`;
}

/**
 * Compute elapsed time for a run given an explicit `now` (ms epoch).
 * @param {{startedAt: string, finishedAt?: string|null}} run
 * @param {number} now
 * @returns {number}
 */
export function elapsedMs(run, now) {
  const start = Date.parse(run.startedAt);
  if (!Number.isFinite(start)) return 0;
  const end = run.finishedAt ? Date.parse(run.finishedAt) : now;
  if (!Number.isFinite(end)) return 0;
  return Math.max(0, end - start);
}

/**
 * Human-readable stage label with a safe fallback.
 * @param {string|null|undefined} stage
 * @returns {string}
 */
export function stageLabel(stage) {
  return stage && stage.length > 0 ? stage : '—';
}
