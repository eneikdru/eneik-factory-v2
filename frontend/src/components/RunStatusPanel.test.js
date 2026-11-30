import { describe, it, expect } from 'vitest';
import { createRunStatusApi, elapsedMs, formatDuration } from '../lib/runStatusApi.js';

/**
 * Deterministic fetch double: no network, no clock, no randomness.
 * @param {Record<string, {status: number, body: any}>} routes
 */
function fakeFetch(routes) {
  const calls = [];
  const impl = async (url, init = {}) => {
    const method = init.method || 'GET';
    const key = `${method} ${url}`;
    calls.push(key);
    const route = routes[key];
    if (!route) {
      return {
        ok: false,
        status: 404,
        json: async () => ({ message: `no route for ${key}` })
      };
    }
    return {
      ok: route.status >= 200 && route.status < 300,
      status: route.status,
      json: async () => route.body
    };
  };
  impl.calls = calls;
  return impl;
}

const RUN_FAILED = {
  id: 'run-1',
  status: 'failed',
  currentStage: 'verify',
  lastCompletedStage: 'build',
  startedAt: '2026-01-01T00:00:00Z',
  finishedAt: '2026-01-01T00:02:31Z',
  failureReason: 'test suite failed',
  stages: [
    { name: 'build', status: 'succeeded', startedAt: '2026-01-01T00:00:00Z', finishedAt: '2026-01-01T00:01:00Z' },
    { name: 'verify', status: 'failed', startedAt: '2026-01-01T00:01:00Z', finishedAt: '2026-01-01T00:02:31Z' }
  ]
};

describe('runStatusApi', () => {
  it('lists runs from the /runs endpoint', async () => {
    const fetchImpl = fakeFetch({
      'GET /api/runs': { status: 200, body: [RUN_FAILED] }
    });
    const api = createRunStatusApi('/api', fetchImpl);
    const runs = await api.listRuns();
    expect(runs).toHaveLength(1);
    expect(runs[0].id).toBe('run-1');
    expect(fetchImpl.calls).toEqual(['GET /api/runs']);
  });

  it('retries a failed run with POST', async () => {
    const retried = { ...RUN_FAILED, status: 'running', finishedAt: null };
    const fetchImpl = fakeFetch({
      'POST /api/runs/run-1/retry': { status: 200, body: retried }
    });
    const api = createRunStatusApi('/api', fetchImpl);
    const updated = await api.retryRun('run-1');
    expect(updated.status).toBe('running');
    expect(fetchImpl.calls).toEqual(['POST /api/runs/run-1/retry']);
  });

  it('surfaces the server message on a rejected action', async () => {
    const fetchImpl = fakeFetch({
      'POST /api/runs/run-1/retry': { status: 409, body: { message: 'run already finished' } }
    });
    const api = createRunStatusApi('/api', fetchImpl);
    await expect(api.retryRun('run-1')).rejects.toThrow('run already finished');
  });
});

describe('elapsed and duration formatting', () => {
  it('uses the injected clock for a running run', () => {
    const now = Date.parse('2026-01-01T00:00:07Z');
    expect(elapsedMs('2026-01-01T00:00:00Z', null, now)).toBe(7000);
  });

  it('uses the finish time for a finished run', () => {
    const now = Date.parse('2026-01-01T09:00:00Z');
    expect(elapsedMs('2026-01-01T00:00:00Z', '2026-01-01T00:02:31Z', now)).toBe(151000);
  });

  it('never returns a negative elapsed value', () => {
    const now = Date.parse('2026-01-01T00:00:00Z');
    expect(elapsedMs('2026-01-01T00:00:10Z', null, now)).toBe(0);
  });

  it('formats seconds, minutes and hours', () => {
    expect(formatDuration(7000)).toBe('7s');
    expect(formatDuration(151000)).toBe('2m 31s');
    expect(formatDuration(3849000)).toBe('1h 04m 09s');
  });
});
