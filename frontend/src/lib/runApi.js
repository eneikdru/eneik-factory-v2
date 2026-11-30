/**
 * Minimal client for the operator run status/control surface.
 * Endpoints follow docs/contracts/RunStatus.openapi.yaml.
 */

const DEFAULT_BASE = '/api';

async function request(baseUrl, path, options = {}) {
  const res = await fetch(`${baseUrl}${path}`, {
    headers: { 'Content-Type': 'application/json', ...(options.headers || {}) },
    ...options
  });
  if (!res.ok) {
    let detail = `HTTP ${res.status}`;
    try {
      const body = await res.json();
      if (body && body.message) detail = body.message;
    } catch (_e) {
      // response had no JSON body; keep the status-based detail
    }
    throw new Error(detail);
  }
  if (res.status === 204) return null;
  return res.json();
}

export function createRunApi(baseUrl = DEFAULT_BASE) {
  return {
    listRuns() {
      return request(baseUrl, '/runs');
    },
    retryRun(runId) {
      return request(baseUrl, `/runs/${encodeURIComponent(runId)}/retry`, {
        method: 'POST'
      });
    },
    resumeRun(runId) {
      return request(baseUrl, `/runs/${encodeURIComponent(runId)}/resume`, {
        method: 'POST'
      });
    }
  };
}

export function formatElapsed(startedAt, nowMs = Date.now()) {
  if (!startedAt) return '—';
  const start = new Date(startedAt).getTime();
  if (Number.isNaN(start)) return '—';
  const totalSeconds = Math.max(0, Math.floor((nowMs - start) / 1000));
  const hours = Math.floor(totalSeconds / 3600);
  const minutes = Math.floor((totalSeconds % 3600) / 60);
  const seconds = totalSeconds % 60;
  if (hours > 0) {
    return `${hours}h ${String(minutes).padStart(2, '0')}m`;
  }
  if (minutes > 0) {
    return `${minutes}m ${String(seconds).padStart(2, '0')}s`;
  }
  return `${seconds}s`;
}

export function isFailed(run) {
  return run && (run.status === 'FAILED' || run.status === 'failed');
}
