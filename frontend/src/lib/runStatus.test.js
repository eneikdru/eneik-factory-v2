import { describe, it, expect } from 'vitest';
import {
  RUN_STATUS,
  describeRun,
  formatElapsed,
  isFailed,
  isUnblockable,
  statusLabel,
} from './runStatus.js';

// Fixed clock: every assertion below is reproducible.
const NOW = 1_700_000_000_000;

describe('formatElapsed', () => {
  it('returns an em dash when the start is missing', () => {
    expect(formatElapsed(null, null, NOW)).toBe('\u2014');
    expect(formatElapsed(undefined, undefined, NOW)).toBe('\u2014');
  });

  it('returns an em dash for an inverted range', () => {
    expect(formatElapsed(NOW, NOW - 1000, NOW)).toBe('\u2014');
  });

  it('formats seconds, minutes and hours', () => {
    expect(formatElapsed(NOW - 5_000, null, NOW)).toBe('5s');
    expect(formatElapsed(NOW - 65_000, null, NOW)).toBe('1m 5s');
    expect(formatElapsed(NOW - 3_725_000, null, NOW)).toBe('1h 2m');
  });

  it('uses the explicit end time when the run has finished', () => {
    expect(formatElapsed(NOW - 10_000, NOW - 4_000, NOW)).toBe('6s');
  });
});

describe('status helpers', () => {
  it('labels known statuses and falls back for unknown ones', () => {
    expect(statusLabel(RUN_STATUS.RUNNING)).toBe('Running');
    expect(statusLabel(RUN_STATUS.FAILED)).toBe('Failed');
    expect(statusLabel('weird')).toBe('Unknown');
  });

  it('marks only failed and paused runs as unblockable', () => {
    expect(isUnblockable(RUN_STATUS.FAILED)).toBe(true);
    expect(isUnblockable(RUN_STATUS.PAUSED)).toBe(true);
    expect(isUnblockable(RUN_STATUS.RUNNING)).toBe(false);
    expect(isUnblockable(RUN_STATUS.SUCCEEDED)).toBe(false);
  });

  it('detects failures', () => {
    expect(isFailed(RUN_STATUS.FAILED)).toBe(true);
    expect(isFailed(RUN_STATUS.RUNNING)).toBe(false);
  });
});

describe('describeRun', () => {
  it('derives stage, elapsed and flags for a failed run', () => {
    const model = describeRun(
      {
        id: 'run-1',
        status: RUN_STATUS.FAILED,
        stages: ['fetch', 'build', 'test'],
        startedAt: NOW - 90_000,
        endedAt: NOW - 30_000,
      },
      NOW,
    );
    expect(model.id).toBe('run-1');
    expect(model.statusLabel).toBe('Failed');
    expect(model.currentStage).toBe('test');
    expect(model.lastCompletedStage).toBe('build');
    expect(model.elapsed).toBe('1m 0s');
    expect(model.failed).toBe(true);
    expect(model.unblockable).toBe(true);
  });

  it('tolerates an empty run without throwing', () => {
    const model = describeRun({}, NOW);
    expect(model.statusLabel).toBe('Unknown');
    expect(model.currentStage).toBe('\u2014');
    expect(model.lastCompletedStage).toBe('\u2014');
    expect(model.elapsed).toBe('\u2014');
    expect(model.unblockable).toBe(false);
  });
});
