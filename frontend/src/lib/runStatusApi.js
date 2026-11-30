/**
 * Thin client for the operator run status/control surface.
 *
 * Contract source: docs/contracts/RunStatus.openapi.yaml and
 * docs/contracts/run-status.openapi.yaml. The client is deliberately
 * dependency-free so the component stays testable without a network.
 */

const DEFAULT_BASE = '/api';

/**
 * @typedef {Object} RunView
 * @property {string} id
 * @property {string} status
 * @property {string} currentStage
 * @property {string|null} lastCompletedStage
 * @property {number} elapsedMs
 * @property {boolean} failed
 */

/**
 * @param {string} [baseUrl]
 * @param {typeof fetch} [fetchImpl]
 */
export function createRunStatusApi(baseUrl = DEFAULT_BASE, fetchImpl = fetch) {
  /**
   * @param {string} path
   * @param {RequestInit} [init]
   */
  async function request(path, init) {
    const response = await fetchImpl(`${baseUrl}${path}`, {
      headers: { Accept: 'application/json', ...(init?.headers ?? {}) },
      ...init
    });
    if (!response.ok) {
      throw new Error(`Request failed: ${response.status}`);
    }
    return response.json();
  }

  return {
    /** @returns {Promise<RunView[]>} */
    async listRuns() {
      const payload = await request('/runs');
      const runs = Array.isArray(payload) ? payload : payload?.runs ?? [];
      return runs.map(normalizeRun);
    },

    /**
     * @param {string} runId
     * @returns {Promise<RunView>}
     */
    async retryRun(runId) {
      const payload = await request(`/runs/${encodeURIComponent(runId)}/retry`, {
        method: 'POST'
      });
      return normalizeRun(payload);
    },

    /**
     * @param {string} runId
     * @returns {Promise<RunView>}
     */
    async resumeRun(runId) {
      const payload = await request(`/runs/${encodeURIComponent(runId)}/resume`, {
        method: 'POST'
      });
      return normalizeRun(payload);
    }
  };
}

/**
 * Coerces an API payload into the shape the view renders. Numeric fields are
 * parsed explicitly because JSON numbers may arrive as strings.
 *
 * @param {any} raw
 * @returns {RunView}
 */
export function normalizeRun(raw) {
  const status = String(raw?.status ?? 'UNKNOWN');
  const elapsedMs = Number(raw?.elapsedMs ?? raw?.elapsed_ms ?? 0);
  return {
    id: String(raw?.id ?? raw?.runId ?? ''),
    status,
    currentStage: String(raw?.currentStage ?? raw?.current_stage ?? '—'),
    lastCompletedStage:
      raw?.lastCompletedStage ?? raw?.last_completed_stage ?? null,
    elapsedMs: Number.isFinite(elapsedMs) ? elapsedMs : 0,
    failed: status === 'FAILED' || raw?.failed === true
  };
}

/**
 * Formats a millisecond duration as a compact human string.
 *
 * @param {number} ms
 * @returns {string}
 */
export function formatElapsed(ms) {
  const totalSeconds = Math.max(0, Math.floor(ms / 1000));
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
