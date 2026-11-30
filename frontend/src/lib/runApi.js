// Run status API client for the operator control surface.
// All side effects (fetch, clock) are injectable so tests are deterministic.

export const RUN_STATUS = Object.freeze({
  RUNNING: 'RUNNING',
  FAILED: 'FAILED',
  SUCCEEDED: 'SUCCEEDED',
  PENDING: 'PENDING'
});

/**
 * @param {object} [options]
 * @param {typeof fetch} [options.fetchImpl]
 * @param {() => number} [options.now]
 * @param {string} [options.baseUrl]
 */
export function createRunApi(options = {}) {
  const fetchImpl = options.fetchImpl || (typeof fetch !== 'undefined' ? fetch.bind(globalThis) : null);
  const now = options.now || (() => Date.now());
  const baseUrl = options.baseUrl || '';

  if (!fetchImpl) {
    throw new Error('createRunApi requires a fetch implementation');
  }

  async function request(path, init) {
    const response = await fetchImpl(baseUrl + path, {
      headers: { Accept: 'application/json', 'Content-Type': 'application/json' },
      ...init
    });
    if (!response.ok) {
      const text = await safeText(response);
      throw new Error('Request failed (' + response.status + '): ' + text);
    }
    return response.json();
  }

  return {
    /** Fetch the list of runs for the operator view. */
    async listRuns() {
      const payload = await request('/api/runs', { method: 'GET' });
      const runs = Array.isArray(payload) ? payload : payload && payload.runs;
      return (runs || []).map(normalizeRun);
    },

    /** Retry a failed run. */
    async retryRun(runId) {
      return request('/api/runs/' + encodeURIComponent(runId) + '/retry', { method: 'POST' });
    },

    /** Resume a paused run. */
    async resumeRun(runId) {
      return request('/api/runs/' + encodeURIComponent(runId) + '/resume', { method: 'POST' });
    },

    now
  };
}

async function safeText(response) {
  try {
    return await response.text();
  } catch (_err) {
    return '';
  }
}

/**
 * Normalize a raw run record into the shape the UI renders.
 * Elapsed time is derived from startedAt and (finishedAt or now).
 */
export function normalizeRun(raw, nowMs) {
  const startedAt = parseTime(raw && (raw.startedAt || raw.started_at));
  const finishedAt = parseTime(raw && (raw.finishedAt || raw.finished_at));
  const reference = finishedAt != null ? finishedAt : (typeof nowMs === 'number' ? nowMs : Date.now());
  const elapsedMs = startedAt != null ? Math.max(0, reference - startedAt) : null;
  return {
    id: String(raw && (raw.id || raw.runId || raw.run_id) || ''),
    status: String(raw && raw.status || 'PENDING').toUpperCase(),
    currentStage: raw && (raw.currentStage || raw.current_stage) || null,
    lastCompletedStage: raw && (raw.lastCompletedStage || raw.last_completed_stage) || null,
    startedAt,
    finishedAt,
    elapsedMs
  };
}

function parseTime(value) {
  if (value == null) return null;
  if (typeof value === 'number') return value;
  const parsed = Date.parse(value);
  return Number.isNaN(parsed) ? null : parsed;
}

/** Format a millisecond duration as a compact human string. */
export function formatElapsed(ms) {
  if (ms == null || !Number.isFinite(ms)) return '\u2014';
  const totalSeconds = Math.floor(ms / 1000);
  const hours = Math.floor(totalSeconds / 3600);
  const minutes = Math.floor((totalSeconds % 3600) / 60);
  const seconds = totalSeconds % 60;
  if (hours > 0) return hours + 'h ' + minutes + 'm';
  if (minutes > 0) return minutes + 'm ' + seconds + 's';
  return seconds + 's';
}
