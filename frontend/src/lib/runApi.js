// Minimal API client for the operator run-status surface.
// Keeps fetch concerns out of the Svelte component so the view stays declarative.

const DEFAULT_BASE = '/api';

/**
 * @typedef {Object} RunView
 * @property {string} id
 * @property {string} pipelineName
 * @property {'running'|'failed'|'succeeded'|'queued'} status
 * @property {string|null} currentStage
 * @property {string|null} lastCompletedStage
 * @property {string} startedAt ISO-8601 timestamp
 * @property {string|null} finishedAt ISO-8601 timestamp
 */

/**
 * @param {string} [base]
 */
export function createRunApi(base = DEFAULT_BASE) {
  /**
   * @param {string} path
   * @param {RequestInit} [init]
   */
  async function request(path, init) {
    const response = await fetch(`${base}${path}`, {
      headers: { Accept: 'application/json', ...(init && init.headers) },
      ...init
    });
    if (!response.ok) {
      const detail = await safeText(response);
      throw new Error(`Request failed (${response.status}): ${detail}`);
    }
    return response.json();
  }

  return {
    /** @returns {Promise<RunView[]>} */
    async listRuns() {
      const payload = await request('/runs');
      return Array.isArray(payload) ? payload : payload.runs ?? [];
    },

    /**
     * @param {string} runId
     * @returns {Promise<RunView>}
     */
    async retryRun(runId) {
      return request(`/runs/${encodeURIComponent(runId)}/retry`, { method: 'POST' });
    },

    /**
     * @param {string} runId
     * @returns {Promise<RunView>}
     */
    async resumeRun(runId) {
      return request(`/runs/${encodeURIComponent(runId)}/resume`, { method: 'POST' });
    }
  };
}

/**
 * @param {Response} response
 * @returns {Promise<string>}
 */
async function safeText(response) {
  try {
    return await response.text();
  } catch {
    return response.statusText;
  }
}
