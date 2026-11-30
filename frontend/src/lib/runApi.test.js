import { describe, it, expect } from 'vitest';
import { createRunApi, normalizeRun, formatElapsed } from './runApi.js';

function fakeFetch(handler) {
  return async (url, init) => handler(url, init);
}

function jsonResponse(body, status = 200) {
  return {
    ok: status >= 200 && status < 300,
    status,
    async json() {
      return body;
    },
    async text() {
      return JSON.stringify(body);
    }
  };
}

describe('normalizeRun', () => {
  it('derives elapsed time from startedAt and a fixed now', () => {
    const run = normalizeRun(
      { id: 'r1', status: 'running', startedAt: '2026-01-01T00:00:00.000Z', currentStage: 'build' },
      Date.parse('2026-01-01T00:01:30.000Z')
    );
    expect(run.status).toBe('RUNNING');
    expect(run.elapsedMs).toBe(90000);
    expect(run.currentStage).toBe('build');
  });

  it('uses finishedAt when present', () => {
    const run = normalizeRun(
      {
        id: 'r2',
        status: 'failed',
        startedAt: '2026-01-01T00:00:00.000Z',
        finishedAt: '2026-01-01T00:00:10.000Z'
      },
      Date.parse('2026-01-01T01:00:00.000Z')
    );
    expect(run.elapsedMs).toBe(10000);
  });
});

describe('formatElapsed', () => {
  it('formats seconds, minutes and hours', () => {
    expect(formatElapsed(5000)).toBe('5s');
    expect(formatElapsed(65000)).toBe('1m 5s');
    expect(formatElapsed(3 * 3600 * 1000 + 5 * 60 * 1000)).toBe('3h 5m');
    expect(formatElapsed(null)).toBe('\u2014');
  });
});

describe('createRunApi', () => {
  it('lists and normalizes runs', async () => {
    const api = createRunApi({
      fetchImpl: fakeFetch(async (url) => {
        expect(url).toBe('/api/runs');
        return jsonResponse([{ id: 'r1', status: 'FAILED', startedAt: '2026-01-01T00:00:00.000Z' }]);
      }),
      now: () => Date.parse('2026-01-01T00:00:05.000Z')
    });
    const runs = await api.listRuns();
    expect(runs).toHaveLength(1);
    expect(runs[0].status).toBe('FAILED');
    expect(runs[0].elapsedMs).toBe(5000);
  });

  it('posts retry and resume to the correct endpoints', async () => {
    const calls = [];
    const api = createRunApi({
      fetchImpl: fakeFetch(async (url, init) => {
        calls.push({ url, method: init.method });
        return jsonResponse({ ok: true });
      })
    });
    await api.retryRun('r1');
    await api.resumeRun('r2');
    expect(calls).toEqual([
      { url: '/api/runs/r1/retry', method: 'POST' },
      { url: '/api/runs/r2/resume', method: 'POST' }
    ]);
  });

  it('throws on non-ok responses', async () => {
    const api = createRunApi({
      fetchImpl: fakeFetch(async () => jsonResponse({ error: 'boom' }, 500))
    });
    await expect(api.listRuns()).rejects.toThrow(/500/);
  });
});
