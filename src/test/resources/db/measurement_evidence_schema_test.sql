-- Focused schema verification for the measurement evidence tables.
-- Run against a database where V20261129223435304 has been applied.
-- Each statement must succeed; a failure aborts the verification.

-- 1. Dispatch attempt stores worker id, duration, outcome and configuration version.
INSERT INTO dispatch_attempt (
    task_identity, correlation_id, worker_id, configuration_version,
    attempt_number, outcome, duration_ms, started_at, finished_at
) VALUES (
    'task-1', 'corr-1', 'worker-a', 'cfg-1',
    1, 'FAILED', 1200, '2026-11-29T10:00:00Z', '2026-11-29T10:00:01.2Z'
);

-- 2. Requeued task completing on another worker links to the same task identity.
INSERT INTO dispatch_attempt (
    task_identity, correlation_id, worker_id, configuration_version,
    attempt_number, outcome, duration_ms, started_at, finished_at
) VALUES (
    'task-1', 'corr-1', 'worker-b', 'cfg-1',
    2, 'COMPLETED', 800, '2026-11-29T10:00:02Z', '2026-11-29T10:00:02.8Z'
);

-- 3. Shadow A/B arms share one correlation id and one task input reference.
INSERT INTO ab_run (
    correlation_id, task_identity, task_input_ref, arm, worker_id,
    configuration_version, outcome, duration_ms, started_at, finished_at
) VALUES (
    'corr-2', 'task-2', 'input-ref-2', 'CONTROL', 'worker-a',
    'cfg-1', 'COMPLETED', 500, '2026-11-29T11:00:00Z', '2026-11-29T11:00:00.5Z'
);

INSERT INTO ab_run (
    correlation_id, task_identity, task_input_ref, arm, worker_id,
    configuration_version, outcome, duration_ms, started_at, finished_at
) VALUES (
    'corr-2', 'task-2', 'input-ref-2', 'TREATMENT', 'worker-b',
    'cfg-1', 'COMPLETED', 450, '2026-11-29T11:00:00Z', '2026-11-29T11:00:00.45Z'
);

-- 4. Calibration window query returns only records from one configuration window.
SELECT COUNT(*) FROM dispatch_attempt
WHERE configuration_version = 'cfg-1'
  AND finished_at >= '2026-11-29T00:00:00Z'
  AND finished_at <  '2026-11-30T00:00:00Z';

SELECT COUNT(*) FROM ab_run
WHERE configuration_version = 'cfg-1'
  AND finished_at >= '2026-11-29T00:00:00Z'
  AND finished_at <  '2026-11-30T00:00:00Z';
