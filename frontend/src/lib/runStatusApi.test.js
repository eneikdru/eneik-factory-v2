import { describe, it, expect } from 'vitest';
import { createRunStatusApi, formatElapsed } from './runStatusApi.js';

/**
 * Deterministic stub fetch: no real network, no timers, no randomness.
 * Each call returns a canned response keyed by method+path.
 */
function stubFetch(routes) {
  const calls = [];
  const impl = async (url, init = {}) => {
    const method = init.method ?? 'GET';
    calls.push({ url, method });
    const key = `${method} ${url}`;
    const handler = routes[key];
    if (!handler) {
      return {
        ok: false,
        status: 404,
        text: async () => `no route for ${key}`,
        json: async () => ({})
      };
    }
    const body = handler();
    return {
      ok: true,
      status: 200,
      text: async () => JSON.stringify(body),
      json: async () => body
    };
  };
  return { impl, calls };
}

describe('formatElapsed', () => {
  it('formats sub-minute durations as seconds', () => {
    expect(formatElapsed(0)).toBe('0s');
    expect(formatElapsed(45_000)).toBe('45s');
  });

  it('formats minute-scale durations', () => {
    expect(formatElapsed(125_000)).toBe('2m 5s');
  });

  it('formats hour-scale durations', () => {
    expect(formatElapsed(3_725_000)).toBe('1h 2m');
  });

  it('returns a placeholder for invalid input', () => {
    expect(formatElapsed(-1)).toBe('—');
    expect(formatElapsed(Number.NaN)).toBe('—');
  });
});

describe('createRunStatusApi', () => {
  it('lists runs from the runs endpoint', async () => {
    const { impl, calls } = stubFetch({
      'GET /api/runs': () => [
        {
          id: 'run-1',
          status: 'FAILED',
          currentStage: 'build',
          lastCompletedStage: 'test',
          elapsedMs: 12_000
        }
      ]
    });
    const api = createRunStatusApi({ fetchImpl: impl });
    const runs = await api.listRuns();

    expect(runs).toHaveLength(1);
    expect(runs[0].id).toBe('run-1');
    expect(calls).toEqual([{ url: '/api/runs', method: 'GET' }]);
  });

  it('posts a retry for a specific run', async () => {
    const { impl, calls } = stubFetch({
      'POST /api/runs/run-1/retry': () => ({ runId: 'run-1', accepted: true })
    });
    const api = createRunStatusApi({ fetchImpl: impl });
    const result = await api.retryRun('run-1');

    expect(result.accepted).toBe(true);
    expect(calls).toEqual([{ url: '/api/runs/run-1/retry', method: 'POST' }]);
  });

  it('posts a resume for a specific run', async () => {
    const { impl, calls } = stubFetch({
      'POST /api/runs/run-2/resume': () => ({ runId: 'run-2', accepted: true })
    });
    const api = createRunStatusApi({ fetchImpl: impl });
    const result = await api.resumeRun('run-2');

    expect(result.accepted).toBe(true);
    expect(calls).toEqual([{ url: '/api/runs/run-2/resume', method: 'POST' }]);
  });

  it('surfaces a non-ok response as an error', async () => {
    const { impl } = stubFetch({});
    const api = createRunStatusApi({ fetchImpl: impl });

    await expect(api.retryRun('missing')).rejects.toThrow(/404/);
  });
});
