/**
 * Minimal client for the operator run-status surface.
 * Contract: docs/contracts/RunStatus.openapi.yaml
 */

const DEFAULT_BASE = '/api';

async function request(path, options = {}) {
  const base = options.baseUrl ?? DEFAULT_BASE;
  const res = await fetch(`${base}${path}`, {
    headers: { Accept: 'application/json', ...(options.headers ?? {}) },
    method: options.method ?? 'GET',
    body: options.body,
  });
  if (!res.ok) {
    let detail = `HTTP ${res.status}`;
    try {
      const payload = await res.json();
      if (payload && typeof payload.message === 'string') detail = payload.message;
    } catch {
      // non-JSON error body: keep the status line
    }
    throw new Error(detail);
  }
  if (res.status === 204) return null;
  return res.json();
}

/**
 * @param {{baseUrl?: string}} [options]
 * @returns {Promise<Array<object>>}
 */
export async function listRuns(options = {}) {
  const payload = await request('/runs', options);
  if (Array.isArray(payload)) return payload;
  if (payload && Array.isArray(payload.runs)) return payload.runs;
  return [];
}

/**
 * @param {string} runId
 * @param {{baseUrl?: string}} [options]
 */
export async function retryRun(runId, options = {}) {
  return request(`/runs/${encodeURIComponent(runId)}/retry`, {
    ...options,
    method: 'POST',
  });
}

/**
 * @param {string} runId
 * @param {{baseUrl?: string}} [options]
 */
export async function resumeRun(runId, options = {}) {
  return request(`/runs/${encodeURIComponent(runId)}/resume`, {
    ...options,
    method: 'POST',
  });
}
