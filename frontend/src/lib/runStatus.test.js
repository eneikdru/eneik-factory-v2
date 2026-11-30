import { describe, it, expect } from 'vitest';
import {
  formatElapsed,
  elapsedMs,
  lastCompletedStage,
  currentStage,
  canRetry,
  canResume,
  isTerminal,
  statusLabel,
} from './runStatus.js';

describe('formatElapsed', () => {
  it('formats sub-minute durations in seconds', () => {
    expect(formatElapsed(0)).toBe('0s');
    expect(formatElapsed(45_000)).toBe('45s');
  });

  it('formats minute-scale durations with padded seconds', () => {
    expect(formatElapsed(192_000)).toBe('3m 12s');
  });

  it('formats hour-scale durations with padded minutes', () => {
    expect(formatElapsed(7_500_000)).toBe('2h 05m');
  });

  it('returns an em dash for invalid input', () => {
    expect(formatElapsed(Number.NaN)).toBe('—');
    expect(formatElapsed(-1)).toBe('—');
  });
});

describe('elapsedMs', () => {
  const now = Date.parse('2026-01-01T00:10:00Z');

  it('uses the injected clock for a running run', () => {
    const run = { startedAt: '2026-01-01T00:00:00Z', finishedAt: null };
    expect(elapsedMs(run, now)).toBe(600_000);
  });

  it('uses finishedAt for a completed run', () => {
    const run = {
      startedAt: '2026-01-01T00:00:00Z',
      finishedAt: '2026-01-01T00:05:00Z',
    };
    expect(elapsedMs(run, now)).toBe(300_000);
  });

  it('returns NaN when the run has no start', () => {
    expect(Number.isNaN(elapsedMs({}, now))).toBe(true);
  });
});

describe('stage derivation', () => {
  const stages = [
    { name: 'plan', status: 'SUCCEEDED' },
    { name: 'build', status: 'SUCCEEDED' },
    { name: 'verify', status: 'FAILED' },
  ];

  it('finds the last completed stage', () => {
    expect(lastCompletedStage(stages)).toBe('build');
  });

  it('finds the current failed stage', () => {
    expect(currentStage(stages)).toBe('verify');
  });

  it('returns null for empty input', () => {
    expect(lastCompletedStage([])).toBeNull();
    expect(currentStage(null)).toBeNull();
  });
});

describe('action gating', () => {
  it('allows retry only for failed runs', () => {
    expect(canRetry({ status: 'FAILED' })).toBe(true);
    expect(canRetry({ status: 'RUNNING' })).toBe(false);
  });

  it('allows resume only for paused or blocked runs', () => {
    expect(canResume({ status: 'PAUSED' })).toBe(true);
    expect(canResume({ status: 'BLOCKED' })).toBe(true);
    expect(canResume({ status: 'FAILED' })).toBe(false);
  });

  it('recognises terminal states', () => {
    expect(isTerminal({ status: 'SUCCEEDED' })).toBe(true);
    expect(isTerminal({ status: 'CANCELLED' })).toBe(true);
    expect(isTerminal({ status: 'RUNNING' })).toBe(false);
  });
});

describe('statusLabel', () => {
  it('maps known statuses to human labels', () => {
    expect(statusLabel('FAILED')).toBe('Failed');
    expect(statusLabel('RUNNING')).toBe('Running');
  });

  it('falls back for unknown statuses', () => {
    expect(statusLabel('WAT')).toBe('Unknown');
  });
});
