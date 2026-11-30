/**
 * API client for the operator run-status and control surface.
 *
 * Contract: docs/contracts/RunStatus.openapi.yaml
 * All calls are plain fetch with JSON; errors are normalized into
 * { ok: false, error } so the UI never has to inspect raw responses.
 */

const DEFAULT_BASE = '/api';

function baseUrl() {
  return (typeof import.meta !== 'undefined' && import.meta.env && import.meta.env.VITE_API_BASE) || DEFAULT_BASE;
}

async function request(path, options = {}) {
  const url = `${baseUrl()}${path}`;
  let response;
  try {
    response = await fetch(url, {
      headers: { 'Content-Type': 'application/json', Accept: 'application/json' },
      ...options
    });
  } catch (networkError) {
    return { ok: false, error: `Network error: ${networkError.message}` };
  }

  if (!response.ok) {
    let detail = `HTTP ${response.status}`;
    try {
      const body = await response.json();
      if (body && body.message) detail = body.message;
    } catch (_ignored) {
      // Non-JSON error body: keep the status code as the message.
    }
    return { ok: false, error: detail, status: response.status };
  }

  if (response.status === 204) return { ok: true, data: null };

  try {
    const data = await response.json();
    return { ok: true, data };
  } catch (parseError) {
    return { ok: false, error: `Invalid JSON response: ${parseError.message}` };
  }
}

/**
 * Fetch the list of runs for the operator view.
 * @returns {Promise<{ok: boolean, data?: Array, error?: string}>}
 */
export function fetchRuns() {
  return request('/runs');
}

/**
 * Retry a failed run. The caller must have already obtained operator
 * confirmation; this function performs the mutation only.
 * @param {string} runId
 */
export function retryRun(runId) {
  return request(`/runs/${encodeURIComponent(runId)}/retry`, { method: 'POST' });
}

/**
 * Resume a paused or interrupted run.
 * @param {string} runId
 */
export function resumeRun(runId) {
  return request(`/runs/${encodeURIComponent(runId)}/resume`, { method: 'POST' });
}

/**
 * Normalize a raw run record from the API into the shape the UI renders.
 * Keeps the component free of defensive null checks.
 * @param {object} raw
 */
export function normalizeRun(raw) {
  const stages = Array.isArray(raw.stages) ? raw.stages : [];
  const completed = stages.filter((s) => s.status === 'COMPLETED');
  const lastCompleted = completed.length > 0 ? completed[completed.length - 1] : null;
  const current = stages.find((s) => s.status === 'RUNNING') || stages.find((s) => s.status === 'FAILED') || null;

  return {
    id: String(raw.id),
    status: String(raw.status || 'UNKNOWN'),
    failed: raw.status === 'FAILED' || stages.some((s) => s.status === 'FAILED'),
    currentStage: current ? current.name : null,
    lastCompletedStage: lastCompleted ? lastCompleted.name : null,
    elapsedMs: typeof raw.elapsedMs === 'number' ? raw.elapsedMs : null,
    startedAt: raw.startedAt || null,
    stages
  };
}

/**
 * Format a millisecond duration as a compact human string.
 * @param {number|null} ms
 */
export function formatElapsed(ms) {
  if (ms === null || ms === undefined || Number.isNaN(ms)) return '\u2014';
  const totalSeconds = Math.max(0, Math.floor(ms / 1000));
  const hours = Math.floor(totalSeconds / 3600);
  const minutes = Math.floor((totalSeconds % 3600) / 60);
  const seconds = totalSeconds % 60;
  if (hours > 0) return `${hours}h ${minutes}m`;
  if (minutes > 0) return `${minutes}m ${seconds}s`;
  return `${seconds}s`;
}
