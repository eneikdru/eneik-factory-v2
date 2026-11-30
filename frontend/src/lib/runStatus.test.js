import { describe, it, expect } from 'vitest';
import {
  RUN_STATES,
  formatElapsed,
  elapsedMs,
  isActionable,
  actionFor,
  sortRuns
} from './runStatus.js';

describe('formatElapsed', () => {
  it('renders zero and negative durations as 0s', () => {
    expect(formatElapsed(0)).toBe('0s');
    expect(formatElapsed(-500)).toBe('0s');
    expect(formatElapsed(NaN)).toBe('0s');
  });

  it('renders seconds, minutes and hours', () => {
    expect(formatElapsed(42_000)).toBe('42s');
    expect(formatElapsed(125_000)).toBe('2m 5s');
    expect(formatElapsed(3_725_000)).toBe('1h 2m');
  });
});

describe('elapsedMs', () => {
  it('uses the injected now for a running run', () => {
    const run = { startedAt: 1_000, finishedAt: null };
    expect(elapsedMs(run, 6_000)).toBe(5_000);
  });

  it('uses finishedAt for a completed run', () => {
    const run = { startedAt: 1_000, finishedAt: 4_000 };
    expect(elapsedMs(run, 99_000)).toBe(3_000);
  });

  it('never returns a negative value on clock skew', () => {
    const run = { startedAt: 10_000, finishedAt: null };
    expect(elapsedMs(run, 5_000)).toBe(0);
  });
});

describe('actionFor / isActionable', () => {
  it('maps failed to retry and paused to resume', () => {
    expect(actionFor(RUN_STATES.FAILED)).toBe('retry');
    expect(actionFor(RUN_STATES.PAUSED)).toBe('resume');
    expect(actionFor(RUN_STATES.RUNNING)).toBeNull();
    expect(actionFor(RUN_STATES.SUCCEEDED)).toBeNull();
  });

  it('marks only failed and paused runs actionable', () => {
    expect(isActionable(RUN_STATES.FAILED)).toBe(true);
    expect(isActionable(RUN_STATES.PAUSED)).toBe(true);
    expect(isActionable(RUN_STATES.RUNNING)).toBe(false);
  });
});

describe('sortRuns', () => {
  it('orders failures first, then running, then the rest', () => {
    const runs = [
      { id: 'a', state: 'succeeded', startedAt: 300 },
      { id: 'b', state: 'running', startedAt: 200 },
      { id: 'c', state: 'failed', startedAt: 100 }
    ];
    expect(sortRuns(runs).map((r) => r.id)).toEqual(['c', 'b', 'a']);
  });

  it('does not mutate the input array', () => {
    const runs = [{ id: 'a', state: 'failed', startedAt: 1 }];
    const copy = [...runs];
    sortRuns(runs);
    expect(runs).toEqual(copy);
  });
});
