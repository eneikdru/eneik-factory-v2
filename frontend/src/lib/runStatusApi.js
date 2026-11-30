// API client for the operator run status and control surface.
// Keeps network concerns out of the Svelte component so the view stays
// a pure function of its inputs (BARCAN-TAG-11: isolate visual noise from data logic).

const DEFAULT_BASE = '/api';

/**
 * @typedef {Object} RunSummary
 * @property {string} id
 * @property {string} status        - e.g. RUNNING | FAILED | SUCCEEDED
 * @property {string} currentStage
 * @property {string|null} lastCompletedStage
 * @property {string} startedAt     - ISO-8601 timestamp
 * @property {string|null} finishedAt
 */

/**
 * @param {string} [base]
 * @returns {string}
 */
function resolveBase(base) {
  return base || DEFAULT_BASE;
}

/**
 * Fetch the list of runs for the operator view.
 * @param {{ base?: string, fetchImpl?: typeof fetch, signal?: AbortSignal }} [options]
 * @returns {Promise<RunSummary[]>}
 */
export async function fetchRuns(options = {}) {
  const { base, fetchImpl = fetch, signal } = options;
  const response = await fetchImpl(`${resolveBase(base)}/runs`, {
    method: 'GET',
    headers: { Accept: 'application/json' },
    signal
  });
  if (!response.ok) {
    throw new Error(`Failed to load runs (HTTP ${response.status})`);
  }
  const payload = await response.json();
  const runs = Array.isArray(payload) ? payload : payload?.runs;
  return Array.isArray(runs) ? runs : [];
}

/**
 * Trigger a retry for a failed run.
 * @param {string} runId
 * @param {{ base?: string, fetchImpl?: typeof fetch }} [options]
 * @returns {Promise<{ id: string, status: string }>}
 */
export async function retryRun(runId, options = {}) {
  const { base, fetchImpl = fetch } = options;
  const response = await fetchImpl(`${resolveBase(base)}/runs/${encodeURIComponent(runId)}/retry`, {
    method: 'POST',
    headers: { Accept: 'application/json' }
  });
  if (!response.ok) {
    throw new Error(`Retry failed (HTTP ${response.status})`);
  }
  return response.json();
}

/**
 * Format elapsed time between two ISO timestamps as a compact human string.
 * Pure and deterministic given its inputs so it is trivially testable.
 * @param {string} startedAt
 * @param {string|null} finishedAt
 * @param {number} [nowMs]
 * @returns {string}
 */
export function formatElapsed(startedAt, finishedAt, nowMs = Date.now()) {
  const start = Date.parse(startedAt);
  if (Number.isNaN(start)) return '—';
  const end = finishedAt ? Date.parse(finishedAt) : nowMs;
  if (Number.isNaN(end) || end < start) return '—';
  const totalSeconds = Math.floor((end - start) / 1000);
  const hours = Math.floor(totalSeconds / 3600);
  const minutes = Math.floor((totalSeconds % 3600) / 60);
  const seconds = totalSeconds % 60;
  if (hours > 0) return `${hours}h ${minutes}m`;
  if (minutes > 0) return `${minutes}m ${seconds}s`;
  return `${seconds}s`;
}
