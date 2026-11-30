/**
 * Read/control client for the operator run-status surface.
 *
 * Contract source: docs/contracts/RunStatus.openapi.yaml and
 * docs/architecture/adr-003-run-transition-history.md.
 *
 * All network access is funnelled through `request()` so tests can inject a
 * deterministic fetch implementation (no global monkey-patching, no clock or
 * random source feeding an asserted code path).
 */

const DEFAULT_BASE = '/api';

/**
 * @typedef {Object} RunStageView
 * @property {string} name
 * @property {'pending'|'running'|'succeeded'|'failed'|'skipped'} status
 * @property {string|null} startedAt ISO-8601 timestamp or null
 * @property {string|null} finishedAt ISO-8601 timestamp or null
 */

/**
 * @typedef {Object} RunView
 * @property {string} id
 * @property {'running'|'failed'|'succeeded'|'cancelled'} status
 * @property {string} currentStage
 * @property {string|null} lastCompletedStage
 * @property {string} startedAt ISO-8601 timestamp
 * @property {string|null} finishedAt ISO-8601 timestamp or null
 * @property {RunStageView[]} stages
 * @property {string|null} failureReason
 */

/**
 * @param {string} baseUrl
 * @param {typeof fetch} fetchImpl
 */
export function createRunStatusApi(baseUrl = DEFAULT_BASE, fetchImpl = globalThis.fetch) {
  if (typeof fetchImpl !== 'function') {
    throw new Error('createRunStatusApi requires a fetch implementation');
  }

  const root = baseUrl.replace(/\/+$/, '');

  /**
   * @param {string} path
   * @param {RequestInit} [init]
   * @returns {Promise<any>}
   */
  async function request(path, init = {}) {
    const response = await fetchImpl(`${root}${path}`, {
      headers: { Accept: 'application/json', ...(init.body ? { 'Content-Type': 'application/json' } : {}) },
      ...init
    });

    if (!response.ok) {
      let detail = `HTTP ${response.status}`;
      try {
        const body = await response.json();
        if (body && typeof body.message === 'string') {
          detail = body.message;
        }
      } catch {
        // Non-JSON error body: keep the status-code detail.
      }
      const error = new Error(detail);
      error.status = response.status;
      throw error;
    }

    if (response.status === 204) {
      return null;
    }
    return response.json();
  }

  return {
    /** @returns {Promise<RunView[]>} */
    async listRuns() {
      const payload = await request('/runs');
      const runs = Array.isArray(payload) ? payload : payload?.runs;
      return Array.isArray(runs) ? runs : [];
    },

    /**
     * @param {string} runId
     * @returns {Promise<RunView>}
     */
    async getRun(runId) {
      return request(`/runs/${encodeURIComponent(runId)}`);
    },

    /**
     * Retry a failed run from its failed stage.
     * @param {string} runId
     * @returns {Promise<RunView>}
     */
    async retryRun(runId) {
      return request(`/runs/${encodeURIComponent(runId)}/retry`, { method: 'POST' });
    },

    /**
     * Resume a run that is paused or blocked on an operator decision.
     * @param {string} runId
     * @returns {Promise<RunView>}
     */
    async resumeRun(runId) {
      return request(`/runs/${encodeURIComponent(runId)}/resume`, { method: 'POST' });
    }
  };
}

/**
 * Elapsed milliseconds between two ISO timestamps. `now` is injectable so the
 * caller (and tests) control the clock instead of reading Date.now() inline.
 *
 * @param {string} startedAt
 * @param {string|null} finishedAt
 * @param {number} now epoch milliseconds
 * @returns {number} non-negative elapsed milliseconds
 */
export function elapsedMs(startedAt, finishedAt, now) {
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

/**
 * Human-readable duration, e.g. "1h 04m 09s", "2m 31s", "7s".
 * @param {number} ms
 * @returns {string}
 */
export function formatDuration(ms) {
  const totalSeconds = Math.floor(Math.max(0, ms) / 1000);
  const hours = Math.floor(totalSeconds / 3600);
  const minutes = Math.floor((totalSeconds % 3600) / 60);
  const seconds = totalSeconds % 60;
  const pad = (value) => String(value).padStart(2, '0');
  if (hours > 0) {
    return `${hours}h ${pad(minutes)}m ${pad(seconds)}s`;
  }
  if (minutes > 0) {
    return `${minutes}m ${pad(seconds)}s`;
  }
  return `${seconds}s`;
}
