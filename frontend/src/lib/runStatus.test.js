import { describe, it, expect } from 'vitest';
import {
  currentStage,
  lastCompletedStage,
  elapsedMs,
  formatElapsed,
  isRetryable,
  sortRunsForOperator
} from './runStatus.js';

const FIXED_NOW = Date.parse('2026-01-01T00:02:00Z');

function run(overrides = {}) {
  return {
    id: 'run-1',
    status: 'running',
    startedAt: '2026-01-01T00:00:00Z',
    finishedAt: null,
    stages: [
      { name: 'build', status: 'succeeded', startedAt: '2026-01-01T00:00:00Z', finishedAt: '2026-01-01T00:00:30Z' },
      { name: 'test', status: 'running', startedAt: '2026-01-01T00:00:30Z', finishedAt: null },
      { name: 'deploy', status: 'pending', startedAt: null, finishedAt: null }
    ],
    ...overrides
  };
}

describe('currentStage', () => {
  it('returns the running stage', () => {
    expect(currentStage(run()).name).toBe('test');
  });

  it('returns the failed stage when nothing is running', () => {
    const r = run({
      status: 'failed',
      stages: [
        { name: 'build', status: 'succeeded' },
        { name: 'test', status: 'failed' },
        { name: 'deploy', status: 'pending' }
      ]
    });
    expect(currentStage(r).name).toBe('test');
  });

  it('returns null for a run without stages', () => {
    expect(currentStage(run({ stages: [] }))).toBeNull();
  });
});

describe('lastCompletedStage', () => {
  it('returns the most recent succeeded stage', () => {
    expect(lastCompletedStage(run()).name).toBe('build');
  });

  it('returns null when nothing succeeded', () => {
    const r = run({ stages: [{ name: 'build', status: 'failed' }] });
    expect(lastCompletedStage(r)).toBeNull();
  });
});

describe('elapsedMs', () => {
  it('uses the injected clock while the run is in progress', () => {
    expect(elapsedMs(run(), FIXED_NOW)).toBe(120000);
  });

  it('uses finishedAt once the run is terminal', () => {
    const r = run({ status: 'failed', finishedAt: '2026-01-01T00:01:00Z' });
    expect(elapsedMs(r, FIXED_NOW)).toBe(60000);
  });

  it('returns null when the run has not started', () => {
    expect(elapsedMs(run({ startedAt: null }), FIXED_NOW)).toBeNull();
  });
});

describe('formatElapsed', () => {
  it('formats seconds', () => {
    expect(formatElapsed(12000)).toBe('12s');
  });

  it('formats minutes and seconds', () => {
    expect(formatElapsed(65000)).toBe('1m 05s');
  });

  it('formats hours and minutes', () => {
    expect(formatElapsed(3725000)).toBe('1h 02m');
  });

  it('renders an em dash for missing values', () => {
    expect(formatElapsed(null)).toBe('\u2014');
  });
});

describe('isRetryable', () => {
  it('is true only for failed runs', () => {
    expect(isRetryable(run({ status: 'failed' }))).toBe(true);
    expect(isRetryable(run({ status: 'running' }))).toBe(false);
    expect(isRetryable(run({ status: 'succeeded' }))).toBe(false);
  });
});

describe('sortRunsForOperator', () => {
  it('orders failed first, then running, then the rest', () => {
    const runs = [
      run({ id: 'a', status: 'succeeded', startedAt: '2026-01-01T00:00:00Z' }),
      run({ id: 'b', status: 'running', startedAt: '2026-01-01T00:01:00Z' }),
      run({ id: 'c', status: 'failed', startedAt: '2026-01-01T00:02:00Z' })
    ];
    expect(sortRunsForOperator(runs).map((r) => r.id)).toEqual(['c', 'b', 'a']);
  });

  it('does not mutate the input array', () => {
    const runs = [run({ id: 'a', status: 'succeeded' }), run({ id: 'b', status: 'failed' })];
    const copy = [...runs];
    sortRunsForOperator(runs);
    expect(runs).toEqual(copy);
  });
});
