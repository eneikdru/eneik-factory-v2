/**
 * API client for the operator run-status and control surface.
 *
 * Contract: docs/contracts/RunStatus.openapi.yaml and
 * docs/contracts/run-status.openapi.yaml.
 *
 * All functions accept an injectable `fetchImpl` so tests can supply a
 * deterministic stub instead of hitting the network.
 */

const DEFAULT_BASE = '/api';

function buildUrl(baseUrl, path) {
  const base = baseUrl || DEFAULT_BASE;
  const trimmed = base.endsWith('/') ? base.slice(0, -1) : base;
  return `${trimmed}${path}`;
}

async function request(fetchImpl, url, options) {
  const response = await fetchImpl(url, options);
  if (!response.ok) {
    let detail = '';
    try {
      detail = await response.text();
    } catch (_err) {
      detail = '';
    }
    const error = new Error(
      `Request failed with status ${response.status}${detail ? `: ${detail}` : ''}`
    );
    error.status = response.status;
    throw error;
  }
  if (response.status === 204) {
    return null;
  }
  return response.json();
}

/**
 * Fetch the list of runs for the operator surface.
 *
 * @param {{ fetchImpl?: Function, baseUrl?: string }} [options]
 * @returns {Promise<Array<object>>}
 */
export async function fetchRuns(options = {}) {
  const fetchImpl = options.fetchImpl || globalThis.fetch;
  const url = buildUrl(options.baseUrl, '/runs');
  const payload = await request(fetchImpl, url, {
    method: 'GET',
    headers: { Accept: 'application/json' }
  });
  if (Array.isArray(payload)) {
    return payload;
  }
  if (payload && Array.isArray(payload.runs)) {
    return payload.runs;
  }
  return [];
}

/**
 * Retry a failed run.
 *
 * @param {string} runId
 * @param {{ fetchImpl?: Function, baseUrl?: string }} [options]
 * @returns {Promise<object|null>}
 */
export async function retryRun(runId, options = {}) {
  const fetchImpl = options.fetchImpl || globalThis.fetch;
  const url = buildUrl(options.baseUrl, `/runs/${encodeURIComponent(runId)}/retry`);
  return request(fetchImpl, url, {
    method: 'POST',
    headers: { Accept: 'application/json', 'Content-Type': 'application/json' },
    body: JSON.stringify({})
  });
}

/**
 * Resume a paused or failed run from its last completed stage.
 *
 * @param {string} runId
 * @param {{ fetchImpl?: Function, baseUrl?: string }} [options]
 * @returns {Promise<object|null>}
 */
export async function resumeRun(runId, options = {}) {
  const fetchImpl = options.fetchImpl || globalThis.fetch;
  const url = buildUrl(options.baseUrl, `/runs/${encodeURIComponent(runId)}/resume`);
  return request(fetchImpl, url, {
    method: 'POST',
    headers: { Accept: 'application/json', 'Content-Type': 'application/json' },
    body: JSON.stringify({})
  });
}

/**
 * Format elapsed milliseconds as a compact human-readable duration.
 * Pure function so it can be unit-tested without a DOM.
 *
 * @param {number} elapsedMs
 * @returns {string}
 */
export function formatElapsed(elapsedMs) {
  if (typeof elapsedMs !== 'number' || !Number.isFinite(elapsedMs) || elapsedMs < 0) {
    return '—';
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
 * Normalize a raw run record into the shape the surface renders.
 * Keeps the component free of defensive field access.
 *
 * @param {object} raw
 * @returns {object}
 */
export function normalizeRun(raw) {
  const run = raw || {};
  const status = typeof run.status === 'string' ? run.status.toLowerCase() : 'unknown';
  return {
    id: run.id != null ? String(run.id) : '',
    status,
    currentStage: run.currentStage || run.current_stage || null,
    lastCompletedStage: run.lastCompletedStage || run.last_completed_stage || null,
    elapsedMs: typeof run.elapsedMs === 'number' ? run.elapsedMs : null,
    failureReason: run.failureReason || run.failure_reason || null,
    isFailed: status === 'failed',
    isRunning: status === 'running' || status === 'in_progress'
  };
}
