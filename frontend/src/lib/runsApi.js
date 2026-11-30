/**
 * Read/control client for the operator run surface.
 *
 * Keeps all network concerns out of the Svelte component so the view stays
 * a pure function of its props/state. Endpoints follow docs/contracts/
 * run-status.openapi.yaml and docs/api/README.md.
 */

const DEFAULT_BASE = '/api';

/**
 * @typedef {Object} RunSummary
 * @property {string} id
 * @property {string} status
 * @property {string} currentStage
 * @property {string|null} lastCompletedStage
 * @property {string} startedAt ISO-8601 timestamp
 * @property {string|null} finishedAt ISO-8601 timestamp
 */

/**
 * @param {string} baseUrl
 * @param {string} path
 * @param {RequestInit} [init]
 */
async function request(baseUrl, path, init) {
  const response = await fetch(`${baseUrl}${path}`, {
    headers: { Accept: 'application/json', ...(init && init.headers) },
    ...init
  });
  if (!response.ok) {
    const detail = await response.text().catch(() => '');
    throw new Error(
      `Request ${path} failed with ${response.status}${detail ? `: ${detail}` : ''}`
    );
  }
  if (response.status === 204) {
    return null;
  }
  return response.json();
}

/**
 * Fetch the runs the operator needs to see: running and failed.
 *
 * @param {{ baseUrl?: string, fetchImpl?: typeof fetch }} [options]
 * @returns {Promise<RunSummary[]>}
 */
export async function fetchRuns(options = {}) {
  const baseUrl = options.baseUrl ?? DEFAULT_BASE;
  const data = await request(baseUrl, '/runs?status=running,failed');
  const runs = Array.isArray(data) ? data : (data && data.runs) || [];
  return runs.map(normalizeRun);
}

/**
 * Ask the backend to retry a failed run.
 *
 * @param {string} runId
 * @param {{ baseUrl?: string }} [options]
 * @returns {Promise<RunSummary>}
 */
export async function retryRun(runId, options = {}) {
  const baseUrl = options.baseUrl ?? DEFAULT_BASE;
  const data = await request(baseUrl, `/runs/${encodeURIComponent(runId)}/retry`, {
    method: 'POST'
  });
  return normalizeRun(data);
}

/**
 * Ask the backend to resume a paused/interrupted run.
 *
 * @param {string} runId
 * @param {{ baseUrl?: string }} [options]
 * @returns {Promise<RunSummary>}
 */
export async function resumeRun(runId, options = {}) {
  const baseUrl = options.baseUrl ?? DEFAULT_BASE;
  const data = await request(baseUrl, `/runs/${encodeURIComponent(runId)}/resume`, {
    method: 'POST'
  });
  return normalizeRun(data);
}

/**
 * Coerce a raw payload into the shape the view expects, tolerating the
 * snake_case/camelCase variance across the two run-status contracts.
 *
 * @param {any} raw
 * @returns {RunSummary}
 */
export function normalizeRun(raw) {
  const run = raw || {};
  return {
    id: String(run.id ?? run.runId ?? ''),
    status: String(run.status ?? 'unknown').toLowerCase(),
    currentStage: String(run.currentStage ?? run.current_stage ?? '—'),
    lastCompletedStage:
      run.lastCompletedStage ?? run.last_completed_stage ?? null,
    startedAt: String(run.startedAt ?? run.started_at ?? ''),
    finishedAt: run.finishedAt ?? run.finished_at ?? null
  };
}

/**
 * Human-readable elapsed time between two ISO timestamps.
 *
 * @param {string} startedAt
 * @param {string|null} finishedAt
 * @param {number} [now] injectable clock for deterministic tests
 * @returns {string}
 */
export function formatElapsed(startedAt, finishedAt, now = Date.now()) {
  const start = Date.parse(startedAt);
  if (Number.isNaN(start)) {
    return '—';
  }
  const end = finishedAt ? Date.parse(finishedAt) : now;
  const safeEnd = Number.isNaN(end) ? now : end;
  const totalSeconds = Math.max(0, Math.floor((safeEnd - start) / 1000));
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
