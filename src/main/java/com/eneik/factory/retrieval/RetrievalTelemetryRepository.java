package com.eneik.factory.retrieval;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import javax.sql.DataSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

/**
 * Persists retrieval decisions for audit and later calibration.
 *
 * <p>Invariants (ENGINEERING_INVARIANTS_CHARTER §1-4):
 * <ul>
 *   <li>Run finalization is a single atomically-guarded UPDATE keyed on the
 *       RUNNING status, so a concurrent finalizer cannot resurrect a finished run.</li>
 *   <li>Selection inserts are idempotent on (run_id, slot_id).</li>
 *   <li>Retention purge deletes whole runs (cascading to selections) so newer
 *       runs never lose referential integrity.</li>
 * </ul>
 */
@Repository
public class RetrievalTelemetryRepository {

    private static final String STATUS_RUNNING = "RUNNING";
    private static final String STATUS_COMPLETED = "COMPLETED";
    private static final String STATUS_DEGRADED = "DEGRADED";

    private final JdbcTemplate jdbc;

    public RetrievalTelemetryRepository(DataSource dataSource) {
        this.jdbc = new JdbcTemplate(Objects.requireNonNull(dataSource, "dataSource"));
    }

    /** Opens a run record in RUNNING state. Idempotent on run_id. */
    public void beginRun(String runId, String queryFingerprint, String tieBreak, Instant createdAt) {
        Objects.requireNonNull(runId, "runId");
        Objects.requireNonNull(queryFingerprint, "queryFingerprint");
        Objects.requireNonNull(tieBreak, "tieBreak");
        Objects.requireNonNull(createdAt, "createdAt");
        jdbc.update(
                "INSERT INTO retrieval_run "
                        + "(run_id, query_fingerprint, tie_break, status, degraded_reason, created_at) "
                        + "VALUES (?, ?, ?, ?, NULL, ?)",
                runId, queryFingerprint, tieBreak, STATUS_RUNNING, Timestamp.from(createdAt));
    }

    /** Records one selection. Idempotent on (run_id, slot_id). */
    public void recordSelection(RetrievalSelection selection) {
        Objects.requireNonNull(selection, "selection");
        jdbc.update(
                "INSERT INTO retrieval_selection "
                        + "(run_id, slot_id, effective_weight, rank_position, failed, failure_reason, created_at) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?)",
                selection.runId(),
                selection.slotId(),
                selection.effectiveWeight(),
                selection.rankPosition(),
                selection.failed(),
                selection.failureReason(),
                Timestamp.from(selection.createdAt()));
    }

    /**
     * Atomically finalizes a run. A failed slot load marks the run DEGRADED
     * (not failed) and records the reason; otherwise the run is COMPLETED.
     *
     * @return true if this call performed the transition, false if the run was
     *         already finalized by a concurrent caller.
     */
    public boolean finalizeRun(String runId, String failedSlotId) {
        Objects.requireNonNull(runId, "runId");
        if (failedSlotId == null) {
            int updated = jdbc.update(
                    "UPDATE retrieval_run SET status = ?, degraded_reason = NULL "
                            + "WHERE run_id = ? AND status = ?",
                    STATUS_COMPLETED, runId, STATUS_RUNNING);
            return updated == 1;
        }
        int updated = jdbc.update(
                "UPDATE retrieval_run SET status = ?, degraded_reason = ? "
                        + "WHERE run_id = ? AND status = ?",
                STATUS_DEGRADED, "failed slot load: " + failedSlotId, runId, STATUS_RUNNING);
        return updated == 1;
    }

    /** Returns all selections for a run in descending effective-weight order. */
    public List<RetrievalSelection> selectionsForRun(String runId) {
        Objects.requireNonNull(runId, "runId");
        return jdbc.query(
                "SELECT run_id, slot_id, effective_weight, rank_position, failed, failure_reason, created_at "
                        + "FROM retrieval_selection WHERE run_id = ? "
                        + "ORDER BY effective_weight DESC, rank_position ASC",
                SELECTION_MAPPER,
                runId);
    }

    /**
     * Purges runs created strictly before {@code cutoff}. Selections cascade,
     * so newer runs keep intact referential integrity.
     *
     * @return number of runs purged.
     */
    public int purgeRunsOlderThan(Instant cutoff) {
        Objects.requireNonNull(cutoff, "cutoff");
        return jdbc.update(
                "DELETE FROM retrieval_run WHERE created_at < ?",
                Timestamp.from(cutoff));
    }

    private static final RowMapper<RetrievalSelection> SELECTION_MAPPER = (rs, rowNum) ->
            new RetrievalSelection(
                    rs.getString("run_id"),
                    rs.getString("slot_id"),
                    rs.getBigDecimal("effective_weight"),
                    rs.getInt("rank_position"),
                    rs.getBoolean("failed"),
                    rs.getString("failure_reason"),
                    rs.getTimestamp("created_at").toInstant());

    /** Immutable audit record of one retrieval selection. */
    public record RetrievalSelection(
            String runId,
            String slotId,
            BigDecimal effectiveWeight,
            int rankPosition,
            boolean failed,
            String failureReason,
            Instant createdAt) {

        public RetrievalSelection {
            Objects.requireNonNull(runId, "runId");
            Objects.requireNonNull(slotId, "slotId");
            Objects.requireNonNull(effectiveWeight, "effectiveWeight");
            Objects.requireNonNull(createdAt, "createdAt");
            if (failed && failureReason == null) {
                throw new IllegalArgumentException("failed selection requires a failureReason");
            }
            if (!failed && failureReason != null) {
                throw new IllegalArgumentException("non-failed selection must not carry a failureReason");
            }
        }
    }

    /** Convenience for callers building a batch of selections. */
    public void recordSelections(List<RetrievalSelection> selections) {
        Objects.requireNonNull(selections, "selections");
        List<Object[]> batch = new ArrayList<>(selections.size());
        for (RetrievalSelection s : selections) {
            batch.add(new Object[] {
                s.runId(), s.slotId(), s.effectiveWeight(), s.rankPosition(),
                s.failed(), s.failureReason(), Timestamp.from(s.createdAt())
            });
        }
        jdbc.batchUpdate(
                "INSERT INTO retrieval_selection "
                        + "(run_id, slot_id, effective_weight, rank_position, failed, failure_reason, created_at) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?)",
                batch);
    }
}
