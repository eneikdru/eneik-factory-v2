import { describe, it, expect } from 'vitest';
import {
  fetchRuns,
  retryRun,
  resumeRun,
  formatElapsed,
  normalizeRun
} from './runStatusApi.js';

function stubFetch(payload, status = 200) {
  const calls = [];
  const impl = async (url, options) => {
    calls.push({ url, options });
    return {
      ok: status >= 200 && status < 300,
      status,
      json: async () => payload,
      text: async () => JSON.stringify(payload)
    };
  };
  impl.calls = calls;
  return impl;
}

describe('formatElapsed', () => {
  it('formats seconds', () => {
    expect(formatElapsed(5000)).toBe('5s');
  });

  it('formats minutes and seconds', () => {
    expect(formatElapsed(125000)).toBe('2m 5s');
  });

  it('formats hours and minutes', () => {
    expect(formatElapsed(3 * 3600 * 1000 + 60000)).toBe('3h 1m');
  });

  it('returns a dash for invalid input', () => {
    expect(formatElapsed(null)).toBe('—');
    expect(formatElapsed(-1)).toBe('—');
  });
});

describe('normalizeRun', () => {
  it('marks failed runs distinctly', () => {
    const run = normalizeRun({ id: 7, status: 'FAILED', currentStage: 'build' });
    expect(run.isFailed).toBe(true);
    expect(run.isRunning).toBe(false);
    expect(run.currentStage).toBe('build');
  });

  it('accepts snake_case fields', () => {
    const run = normalizeRun({
      id: 'r1',
      status: 'running',
      current_stage: 'test',
      last_completed_stage: 'build',
      elapsedMs: 1000
    });
    expect(run.currentStage).toBe('test');
    expect(run.lastCompletedStage).toBe('build');
    expect(run.isRunning).toBe(true);
  });
});

describe('fetchRuns', () => {
  it('returns an array payload', async () => {
    const impl = stubFetch([{ id: 1, status: 'running' }]);
    const runs = await fetchRuns({ fetchImpl: impl });
    expect(runs).toHaveLength(1);
    expect(impl.calls[0].url).toBe('/api/runs');
  });

  it('unwraps a runs envelope', async () => {
    const impl = stubFetch({ runs: [{ id: 2, status: 'failed' }] });
    const runs = await fetchRuns({ fetchImpl: impl });
    expect(runs).toHaveLength(1);
  });
});

describe('retryRun and resumeRun', () => {
  it('posts to the retry endpoint', async () => {
    const impl = stubFetch({ ok: true });
    await retryRun('abc', { fetchImpl: impl });
    expect(impl.calls[0].url).toBe('/api/runs/abc/retry');
    expect(impl.calls[0].options.method).toBe('POST');
  });

  it('posts to the resume endpoint', async () => {
    const impl = stubFetch({ ok: true });
    await resumeRun('abc', { fetchImpl: impl });
    expect(impl.calls[0].url).toBe('/api/runs/abc/resume');
    expect(impl.calls[0].options.method).toBe('POST');
  });

  it('throws on non-2xx responses', async () => {
    const impl = stubFetch({ message: 'nope' }, 500);
    await expect(retryRun('abc', { fetchImpl: impl })).rejects.toThrow(/500/);
  });
});
