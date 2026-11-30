/**
 * Read-only + control client for the operator run-status surface.
 *
 * Contract source: docs/contracts/RunStatus.openapi.yaml
 * All network access is funneled through an injectable `fetchImpl` so tests
 * can supply a deterministic stub (no real timers, no real network).
 */

const DEFAULT_BASE = '/api';

/**
 * @typedef {Object} RunView
 * @property {string} id
 * @property {string} status        - one of: RUNNING | FAILED | SUCCEEDED | PENDING
 * @property {string} currentStage
 * @property {string|null} lastCompletedStage
 * @property {number} elapsedMs
 */

function joinUrl(base, path) {
  const trimmed = base.endsWith('/') ? base.slice(0, -1) : base;
  return `${trimmed}${path}`;
}

async function readJson(response) {
  if (!response.ok) {
    const text = await response.text().catch(() => '');
    throw new Error(
      `Request failed with status ${response.status}${text ? `: ${text}` : ''}`
    );
  }
  return response.json();
}

/**
 * @param {{ baseUrl?: string, fetchImpl?: typeof fetch }} [options]
 */
export function createRunStatusApi(options = {}) {
  const baseUrl = options.baseUrl ?? DEFAULT_BASE;
  const fetchImpl = options.fetchImpl ?? globalThis.fetch;

  if (typeof fetchImpl !== 'function') {
    throw new Error('createRunStatusApi requires a fetch implementation');
  }

  return {
    /** @returns {Promise<RunView[]>} */
    async listRuns() {
      const response = await fetchImpl(joinUrl(baseUrl, '/runs'), {
        method: 'GET',
        headers: { Accept: 'application/json' }
      });
      const body = await readJson(response);
      return Array.isArray(body) ? body : (body.runs ?? []);
    },

    /**
     * @param {string} runId
     * @returns {Promise<{ runId: string, accepted: boolean }>}
     */
    async retryRun(runId) {
      const response = await fetchImpl(
        joinUrl(baseUrl, `/runs/${encodeURIComponent(runId)}/retry`),
        {
          method: 'POST',
          headers: { Accept: 'application/json' }
        }
      );
      return readJson(response);
    },

    /**
     * @param {string} runId
     * @returns {Promise<{ runId: string, accepted: boolean }>}
     */
    async resumeRun(runId) {
      const response = await fetchImpl(
        joinUrl(baseUrl, `/runs/${encodeURIComponent(runId)}/resume`),
        {
          method: 'POST',
          headers: { Accept: 'application/json' }
        }
      );
      return readJson(response);
    }
  };
}

/**
 * Formats an elapsed duration in milliseconds as a compact human string.
 * Pure function: deterministic for a given input, safe to unit test.
 *
 * @param {number} elapsedMs
 * @returns {string}
 */
export function formatElapsed(elapsedMs) {
  if (!Number.isFinite(elapsedMs) || elapsedMs < 0) {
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
