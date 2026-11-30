import { describe, it, expect, vi, beforeEach, afterEach } from 'vitest';
import { createRunApi, formatElapsed, isFailed } from './runApi.js';

describe('runApi', () => {
  let fetchMock;

  beforeEach(() => {
    fetchMock = vi.fn();
    globalThis.fetch = fetchMock;
  });

  afterEach(() => {
    vi.restoreAllMocks();
  });

  it('lists runs from the API', async () => {
    fetchMock.mockResolvedValue({
      ok: true,
      status: 200,
      json: async () => [{ id: 'r1', status: 'RUNNING' }]
    });
    const api = createRunApi('/api');
    const runs = await api.listRuns();
    expect(runs).toHaveLength(1);
    expect(fetchMock).toHaveBeenCalledWith('/api/runs', expect.any(Object));
  });

  it('posts a retry request for a run', async () => {
    fetchMock.mockResolvedValue({
      ok: true,
      status: 200,
      json: async () => ({ id: 'r1', status: 'RUNNING' })
    });
    const api = createRunApi('/api');
    await api.retryRun('r1');
    expect(fetchMock).toHaveBeenCalledWith(
      '/api/runs/r1/retry',
      expect.objectContaining({ method: 'POST' })
    );
  });

  it('surfaces API error messages', async () => {
    fetchMock.mockResolvedValue({
      ok: false,
      status: 409,
      json: async () => ({ message: 'Run is not failed' })
    });
    const api = createRunApi('/api');
    await expect(api.retryRun('r1')).rejects.toThrow('Run is not failed');
  });

  it('formats elapsed time deterministically', () => {
    const start = '2026-01-01T00:00:00Z';
    const now = new Date('2026-01-01T00:01:05Z').getTime();
    expect(formatElapsed(start, now)).toBe('1m 05s');
  });

  it('detects failed runs case-insensitively', () => {
    expect(isFailed({ status: 'FAILED' })).toBe(true);
    expect(isFailed({ status: 'failed' })).toBe(true);
    expect(isFailed({ status: 'RUNNING' })).toBe(false);
  });
});
