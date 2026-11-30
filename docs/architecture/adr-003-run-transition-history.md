# ADR-003: Run and Stage-Transition History Persistence

- Status: Proposed
- Date: 2026-11-29
- Owner role: Data Engineer / DBA (BARCAN-TAG-08)
- Related: ADR-002 (runtime contract)

## Context

The runtime contract (ADR-002) describes runs that advance through stages. Three
consumers need one authoritative history of that advancement:

1. **Resume** after a process crash must restart from the last *successful* stage
   and must not repeat a stage that already completed.
2. **Diagnosis** must answer "what happened to run X, in what order, and how long
   did each stage take".
3. **Stall detection** must find runs whose heartbeat has gone silent past a
   timeout and mark them failed with a stall reason.

Today the repository has no persistence layer: `pom.xml` declares no JDBC/JPA
dependency, `src/main/resources/application.properties` declares no datasource,
and there is no `db/migration` directory. Writing a Flyway migration now would
create a table with no writer and no reader, which cannot be verified by any
focused test. This ADR therefore fixes the *data model and its invariants* so the
slice that introduces persistence implements a reviewed contract rather than an
improvised one.

## Decision

### Table: `run`

One row per run. This is the row the stall detector and the resume path both
read, so it carries the lifecycle state and the heartbeat.

| Column | Type | Constraints | Meaning |
|---|---|---|---|
| `id` | `UUID` | PRIMARY KEY | Run identity |
| `status` | `VARCHAR(16)` | NOT NULL, CHECK IN (`RUNNING`,`SUCCEEDED`,`FAILED`) | Lifecycle state; `SUCCEEDED`/`FAILED` are terminal |
| `current_stage` | `VARCHAR(64)` | NULL | Last stage the run entered |
| `last_successful_stage` | `VARCHAR(64)` | NULL | Resume anchor: the stage a reload restarts *after* |
| `failure_reason` | `VARCHAR(32)` | NULL, CHECK IN (`STALL`,`ERROR`) | Set only when `status = FAILED` |
| `heartbeat_at` | `TIMESTAMPTZ` | NOT NULL | Last liveness signal; stall detection reads this |
| `created_at` | `TIMESTAMPTZ` | NOT NULL | Row creation |
| `updated_at` | `TIMESTAMPTZ` | NOT NULL | Last mutation |

### Table: `run_stage_transition`

Append-only. One row per completed stage attempt. Never updated, never deleted
by application code; retention is a separate, explicit concern.

| Column | Type | Constraints | Meaning |
|---|---|---|---|
| `id` | `BIGSERIAL` | PRIMARY KEY | Insert order |
| `run_id` | `UUID` | NOT NULL, REFERENCES `run`(`id`) | Owning run |
| `stage` | `VARCHAR(64)` | NOT NULL | Stage name |
| `outcome` | `VARCHAR(16)` | NOT NULL, CHECK IN (`SUCCEEDED`,`FAILED`) | Result of the attempt |
| `duration_ms` | `BIGINT` | NOT NULL, CHECK >= 0 | Wall-clock duration of the attempt |
| `recorded_at` | `TIMESTAMPTZ` | NOT NULL | When the transition was persisted |

Indexes:

- `UNIQUE (run_id, stage)` on `run_stage_transition` — this is the structural
guarantee behind "no completed stage is repeated". A second successful write for
the same `(run_id, stage)` is rejected by the database, not by application
 reasoning.
- `(run_id, recorded_at)` — supports ordered diagnosis reads.
- `(status, heartbeat_at)` on `run` — supports the stall sweep.

### Atomicity of a transition write

A stage completion is **one** transaction that does both of:

```sql
INSERT INTO run_stage_transition (run_id, stage, outcome, duration_ms, recorded_at)
VALUES (:run_id, :stage, :outcome, :duration_ms, :now);

UPDATE run
   SET current_stage         = :stage,
       last_successful_stage = CASE WHEN :outcome = 'SUCCEEDED'
                                    THEN :stage
                                    ELSE last_successful_stage END,
       updated_at            = :now
 WHERE id     = :run_id
   AND status = 'RUNNING';
```

Both statements run in the same transaction. If the `UPDATE` affects zero rows
the run is no longer `RUNNING` (it was failed or completed concurrently) and the
whole transaction is rolled back — the transition is not recorded against a dead
run.

### Compare-and-swap on concurrent writes

The `UPDATE ... WHERE id = ? AND status = 'RUNNING'` above is the CAS. It is a
conditional update, never a read-then-save: a concurrent request that already
moved the run to a terminal state cannot be silently overwritten by a stale
writer that read `RUNNING` a moment earlier. The affected-row count is the
arbiter, and the caller must treat `0` as "lost the race", not as success.

### Resume

On reload, the resume path reads `run.last_successful_stage` and continues with
the stage *after* it. Because `last_successful_stage` is only advanced inside the
same transaction that inserted a `SUCCEEDED` transition, the anchor can never
point at a stage whose transition row is missing.

### Stall detection

```sql
UPDATE run
   SET status         = 'FAILED',
       failure_reason = 'STALL',
       updated_at     = :now
 WHERE status       = 'RUNNING'
   AND heartbeat_at < :now - :timeout;
```

This is itself a conditional update, so a run that completes between the sweep's
read and its write is not resurrected as failed.

## Consequences

- The unique `(run_id, stage)` constraint makes "no completed stage is repeated"
a database invariant rather than a convention. If a stage legitimately needs
retries, that is a *new* design decision (a retry counter or an attempt column)
and must be made explicitly, not by dropping the constraint.
- `run_stage_transition` grows without bound. Retention (partition by
`recorded_at`, or a periodic archive) is deliberately out of scope here and is
tracked as a follow-up.
- The migration that creates these tables is **not** part of this ADR. It belongs
to the slice that adds the persistence dependency and the datasource
configuration, so that the migration can be exercised by a real test against a
real database.

## Verification

This ADR is documentation only; it changes no runtime behaviour. It is verified
by review against the acceptance criteria of the run-persistence slice:

- transition record with run id, stage, outcome, duration in one atomic write —
  see *Atomicity of a transition write*;
- resume from last successful stage without repeating a completed stage — see
  *Resume* plus the unique constraint;
- stall detection marks the run failed with a stall reason — see *Stall detection*;
- concurrent writes cannot lose an update — see *Compare-and-swap*.
