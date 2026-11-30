import { describe, expect, it, vi } from 'vitest';
import { createRunStatusApi, formatElapsed, normalizeRun } from './runStatusApi.js';

function jsonResponse(body, ok = true, status = 200) {
  return {
    ok,
    status,
    json: async () => body
  };
}

describe('normalizeRun', () => {
  it('marks FAILED runs as failed and parses elapsed time', () => {
    const run = normalizeRun({
      id: 'run-1',
      status: 'FAILED',
      currentStage: 'build',
      lastCompletedStage: 'test',
      elapsedMs: '125000'
    });
    expect(run.failed).toBe(true);
    expect(run.elapsedMs).toBe(125000);
    expect(run.lastCompletedStage).toBe('test');
  });

  it('falls back to zero for non-numeric elapsed values', () => {
    const run = normalizeRun({ id: 'run-2', status: 'RUNNING', elapsedMs: 'n/a' });
    expect(run.elapsedMs).toBe(0);
    expect(run.failed).toBe(false);
  });
});

describe('formatElapsed', () => {
  it('formats seconds, minutes and hours', () => {
    expect(formatElapsed(5000)).toBe('5s');
    expect(formatElapsed(125000)).toBe('2m 5s');
    expect(formatElapsed(3 * 3600 * 1000)).toBe('3h 0m');
  });
});

describe('createRunStatusApi', () => {
  it('lists runs from a bare array payload', async () => {
    const fetchImpl = vi.fn(async () =>
      jsonResponse([{ id: 'run-1', status: 'RUNNING', currentStage: 'build', elapsedMs: 1000 }])
    );
    const api = createRunStatusApi('/api', fetchImpl);
    const runs = await api.listRuns();
    expect(runs).toHaveLength(1);
    expect(runs[0].currentStage).toBe('build');
    expect(fetchImpl).toHaveBeenCalledWith('/api/runs', expect.any(Object));
  });

  it('posts a retry and returns the updated run', async () => {
    const fetchImpl = vi.fn(async () =>
      jsonResponse({ id: 'run-1', status: 'RUNNING', currentStage: 'build', elapsedMs: 0 })
    );
    const api = createRunStatusApi('/api', fetchImpl);
    const run = await api.retryRun('run-1');
    expect(run.status).toBe('RUNNING');
    expect(fetchImpl).toHaveBeenCalledWith('/api/runs/run-1/retry', expect.objectContaining({ method: 'POST' }));
  });

  it('throws when the server rejects the action', async () => {
    const fetchImpl = vi.fn(async () => jsonResponse({}, false, 409));
    const api = createRunStatusApi('/api', fetchImpl);
    await expect(api.resumeRun('run-1')).rejects.toThrow('Request failed: 409');
  });
});
