import { describe, it, expect, vi } from 'vitest';
import { fetchRuns, retryRun, formatElapsed } from './runStatusApi.js';

function jsonResponse(body, status = 200) {
  return {
    ok: status >= 200 && status < 300,
    status,
    json: async () => body
  };
}

describe('formatElapsed', () => {
  it('formats seconds when under a minute', () => {
    const start = '2026-01-01T00:00:00.000Z';
    const end = '2026-01-01T00:00:42.000Z';
    expect(formatElapsed(start, end)).toBe('42s');
  });

  it('formats minutes and seconds', () => {
    const start = '2026-01-01T00:00:00.000Z';
    const end = '2026-01-01T00:03:05.000Z';
    expect(formatElapsed(start, end)).toBe('3m 5s');
  });

  it('formats hours and minutes', () => {
    const start = '2026-01-01T00:00:00.000Z';
    const end = '2026-01-01T02:10:00.000Z';
    expect(formatElapsed(start, end)).toBe('2h 10m');
  });

  it('uses injected now for running runs', () => {
    const start = '2026-01-01T00:00:00.000Z';
    const nowMs = Date.parse('2026-01-01T00:00:10.000Z');
    expect(formatElapsed(start, null, nowMs)).toBe('10s');
  });

  it('returns a dash for invalid timestamps', () => {
    expect(formatElapsed('not-a-date', null)).toBe('—');
  });
});

describe('fetchRuns', () => {
  it('returns the runs array from a wrapped payload', async () => {
    const fetchImpl = vi.fn().mockResolvedValue(
      jsonResponse({ runs: [{ id: 'r1', status: 'RUNNING' }] })
    );
    const runs = await fetchRuns({ fetchImpl });
    expect(runs).toHaveLength(1);
    expect(runs[0].id).toBe('r1');
    expect(fetchImpl).toHaveBeenCalledWith('/api/runs', expect.objectContaining({ method: 'GET' }));
  });

  it('throws on a non-ok response', async () => {
    const fetchImpl = vi.fn().mockResolvedValue(jsonResponse({}, 500));
    await expect(fetchRuns({ fetchImpl })).rejects.toThrow(/HTTP 500/);
  });
});

describe('retryRun', () => {
  it('posts to the retry endpoint and returns the body', async () => {
    const fetchImpl = vi.fn().mockResolvedValue(jsonResponse({ id: 'r1', status: 'QUEUED' }));
    const result = await retryRun('r1', { fetchImpl });
    expect(result.status).toBe('QUEUED');
    expect(fetchImpl).toHaveBeenCalledWith(
      '/api/runs/r1/retry',
      expect.objectContaining({ method: 'POST' })
    );
  });

  it('throws on a non-ok response', async () => {
    const fetchImpl = vi.fn().mockResolvedValue(jsonResponse({}, 409));
    await expect(retryRun('r1', { fetchImpl })).rejects.toThrow(/HTTP 409/);
  });
});
