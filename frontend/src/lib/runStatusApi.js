/**
 * Minimal API client for the operator run-status surface.
 *
 * Contract: docs/contracts/RunStatus.openapi.yaml
 * Kept dependency-free (fetch only) so the slice adds no new runtime deps.
 */

const DEFAULT_BASE = '/api';

/**
 * @typedef {Object} RunSummary
 * @property {string} id
 * @property {string} status        - e.g. RUNNING | FAILED | SUCCEEDED
 * @property {string} currentStage
 * @property {string|null} lastCompletedStage
 * @property {string} startedAt     - ISO-8601
 * @property {string|null} finishedAt - ISO-8601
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
 *
 * @param {{ base?: string, fetchImpl?: typeof fetch, signal?: AbortSignal }} [options]
 * @returns {Promise<RunSummary[]>}
 */
export async function fetchRuns(options = {}) {
  const base = resolveBase(options.base);
  const doFetch = options.fetchImpl || fetch;
  const response = await doFetch(`${base}/runs`, {
    method: 'GET',
    headers: { Accept: 'application/json' },
    signal: options.signal
  });
  if (!response.ok) {
    throw new Error(`Failed to load runs (HTTP ${response.status})`);
  }
  const payload = await response.json();
  const runs = Array.isArray(payload) ? payload : payload && payload.runs;
  return Array.isArray(runs) ? runs : [];
}

/**
 * Request a retry of a failed run.
 *
 * @param {string} runId
 * @param {{ base?: string, fetchImpl?: typeof fetch, signal?: AbortSignal }} [options]
 * @returns {Promise<{ id: string, status: string }>}
 */
export async function retryRun(runId, options = {}) {
  const base = resolveBase(options.base);
  const doFetch = options.fetchImpl || fetch;
  const response = await doFetch(`${base}/runs/${encodeURIComponent(runId)}/retry`, {
    method: 'POST',
    headers: { Accept: 'application/json' },
    signal: options.signal
  });
  if (!response.ok) {
    throw new Error(`Retry failed (HTTP ${response.status})`);
  }
  return response.json();
}

/**
 * Request a resume of a paused/failed run.
 *
 * @param {string} runId
 * @param {{ base?: string, fetchImpl?: typeof fetch, signal?: AbortSignal }} [options]
 * @returns {Promise<{ id: string, status: string }>}
 */
export async function resumeRun(runId, options = {}) {
  const base = resolveBase(options.base);
  const doFetch = options.fetchImpl || fetch;
  const response = await doFetch(`${base}/runs/${encodeURIComponent(runId)}/resume`, {
    method: 'POST',
    headers: { Accept: 'application/json' },
    signal: options.signal
  });
  if (!response.ok) {
    throw new Error(`Resume failed (HTTP ${response.status})`);
  }
  return response.json();
}

/**
 * Format elapsed milliseconds as a compact human string.
 * Pure function so it is trivially testable and deterministic given inputs.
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
 * Compute elapsed milliseconds between two ISO timestamps.
 * `now` is injectable so tests are reproducible.
 *
 * @param {string} startedAt
 * @param {string|null} finishedAt
 * @param {number} [now]
 * @returns {number}
 */
export function elapsedMs(startedAt, finishedAt, now = Date.now()) {
  const start = Date.parse(startedAt);
  if (Number.isNaN(start)) {
    return 0;
  }
  const end = finishedAt ? Date.parse(finishedAt) : now;
  if (Number.isNaN(end)) {
    return 0;
  }
  return Math.max(0, end - start);
}
