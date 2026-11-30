# Migration verification notes

This directory holds fixtures used by the schema verification test for
`V20261129223435304__evidence_baseline_pool_telemetry.sql`.

The verification command for this slice is:

```
mvn -q -Dtest=EvidenceBaselineSchemaTest test
```

Expected result: `BUILD SUCCESS` with the schema test asserting that

1. `evidence_dispatch_attempt` rejects an `outcome` outside
   `('completed', 'failed', 'cancelled')`;
2. `evidence_dispatch_attempt` rejects a second row with the same
   `(task_id, attempt_no)` pair (idempotent writer);
3. `evidence_ab_arm` rejects a second row with the same
   `(correlation_id, arm)` pair;
4. `evidence_calibration_dispatch` returns no rows for a dispatch whose
   configuration window is still open (`closed_at IS NULL`).
