import { describe, it, expect } from 'vitest';
import { formatElapsed, elapsedMs } from './runStatusApi.js';

describe('formatElapsed', () => {
  it('formats sub-minute durations in seconds', () => {
    expect(formatElapsed(0)).toBe('0s');
    expect(formatElapsed(42_000)).toBe('42s');
  });

  it('formats minute-scale durations', () => {
    expect(formatElapsed(125_000)).toBe('2m 5s');
  });

  it('formats hour-scale durations', () => {
    expect(formatElapsed(3_725_000)).toBe('1h 2m');
  });

  it('clamps invalid input to zero', () => {
    expect(formatElapsed(-1)).toBe('0s');
    expect(formatElapsed(Number.NaN)).toBe('0s');
  });
});

describe('elapsedMs', () => {
  it('uses finishedAt when present', () => {
    const start = '2026-01-01T00:00:00.000Z';
    const end = '2026-01-01T00:01:00.000Z';
    expect(elapsedMs(start, end, Date.parse('2026-01-01T05:00:00.000Z'))).toBe(60_000);
  });

  it('uses injected now when run is still open', () => {
    const start = '2026-01-01T00:00:00.000Z';
    const now = Date.parse('2026-01-01T00:00:30.000Z');
    expect(elapsedMs(start, null, now)).toBe(30_000);
  });

  it('returns zero for unparseable timestamps', () => {
    expect(elapsedMs('not-a-date', null, 0)).toBe(0);
  });
});
