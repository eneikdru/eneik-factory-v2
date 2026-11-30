package com.eneik.factory.retrieval;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Persists retrieval runs and their selections for audit and later calibration.
 *
 * <p>Storage contract (see V20261129223429786__create_retrieval_audit_schema.sql):
 * a run header row plus one selection row per selected slot. A run whose slot
 * load failed is stored with status DEGRADED and the offending slot id, never
 * as a failed run.</p>
 */
public final class RetrievalTelemetryRepository {

    private static final String INSERT_RUN =
            "INSERT INTO retrieval_run "
            + "(run_id, query_text, status, failed_slot_id, started_at, completed_at) "
            + "VALUES (?, ?, ?, ?, ?, ?)";

    private static final String INSERT_SELECTION =
            "INSERT INTO retrieval_selection "
            + "(run_id, slot_id, entity_id, tier, base_weight, effective_weight, "
            + "tie_break, rank_position) "
            + "VALUES (?, ?, ?, ?, ?, ?, ?, ?)";

    private static final String SELECT_BY_RUN =
            "SELECT slot_id, entity_id, tier, base_weight, effective_weight, "
            + "tie_break, rank_position "
            + "FROM retrieval_selection WHERE run_id = ? "
            + "ORDER BY effective_weight DESC, slot_id ASC";

    private static final String PURGE_OLDER_THAN =
            "DELETE FROM retrieval_run WHERE started_at < ?";

    private final Connection connection;

    public RetrievalTelemetryRepository(Connection connection) {
        this.connection = Objects.requireNonNull(connection, "connection");
    }

    /**
     * Writes a completed or degraded run together with its selections in one
     * transaction. Selections are inserted in the order supplied; the caller is
     * responsible for having already ranked them.
     */
    public void recordRun(RetrievalRunRecord run, List<RetrievalSelection> selections)
            throws RetrievalTelemetryException {
        Objects.requireNonNull(run, "run");
        Objects.requireNonNull(selections, "selections");
        boolean previousAutoCommit;
        try {
            previousAutoCommit = connection.getAutoCommit();
            connection.setAutoCommit(false);
        } catch (SQLException e) {
            throw new RetrievalTelemetryException("Unable to open transaction", e);
        }
        try {
            insertRun(run);
            int rank = 1;
            for (RetrievalSelection selection : selections) {
                insertSelection(run.runId(), selection, rank++);
            }
            connection.commit();
        } catch (SQLException e) {
            rollbackQuietly();
            throw new RetrievalTelemetryException("Unable to record retrieval run " + run.runId(), e);
        } finally {
            restoreAutoCommit(previousAutoCommit);
        }
    }

    /** Returns all selections for a run in descending effective-weight order. */
    public List<RetrievalSelection> selectionsForRun(String runId)
            throws RetrievalTelemetryException {
        Objects.requireNonNull(runId, "runId");
        List<RetrievalSelection> result = new ArrayList<>();
        try (PreparedStatement statement = connection.prepareStatement(SELECT_BY_RUN)) {
            statement.setString(1, runId);
            try (ResultSet rs = statement.executeQuery()) {
                while (rs.next()) {
                    result.add(new RetrievalSelection(
                            rs.getString("slot_id"),
                            rs.getString("entity_id"),
                            rs.getString("tier"),
                            rs.getBigDecimal("base_weight"),
                            rs.getBigDecimal("effective_weight"),
                            rs.getString("tie_break")));
                }
            }
        } catch (SQLException e) {
            throw new RetrievalTelemetryException("Unable to read selections for run " + runId, e);
        }
        return result;
    }

    /**
     * Purges runs started before the given instant. Selections are removed by
     * the ON DELETE CASCADE foreign key, so newer runs keep their integrity.
     * Returns the number of purged runs.
     */
    public int purgeRunsStartedBefore(Instant cutoff) throws RetrievalTelemetryException {
        Objects.requireNonNull(cutoff, "cutoff");
        try (PreparedStatement statement = connection.prepareStatement(PURGE_OLDER_THAN)) {
            statement.setTimestamp(1, Timestamp.from(cutoff));
            return statement.executeUpdate();
        } catch (SQLException e) {
            throw new RetrievalTelemetryException("Unable to purge retrieval runs", e);
        }
    }

    private void insertRun(RetrievalRunRecord run) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(INSERT_RUN)) {
            statement.setString(1, run.runId());
            statement.setString(2, run.queryText());
            statement.setString(3, run.status());
            if (run.failedSlotId() == null) {
                statement.setNull(4, java.sql.Types.VARCHAR);
            } else {
                statement.setString(4, run.failedSlotId());
            }
            statement.setTimestamp(5, Timestamp.from(run.startedAt()));
            if (run.completedAt() == null) {
                statement.setNull(6, java.sql.Types.TIMESTAMP_WITH_TIMEZONE);
            } else {
                statement.setTimestamp(6, Timestamp.from(run.completedAt()));
            }
            statement.executeUpdate();
        }
    }

    private void insertSelection(String runId, RetrievalSelection selection, int rank)
            throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(INSERT_SELECTION)) {
            statement.setString(1, runId);
            statement.setString(2, selection.slotId());
            statement.setString(3, selection.entityId());
            statement.setString(4, selection.tier());
            statement.setBigDecimal(5, selection.baseWeight());
            statement.setBigDecimal(6, selection.effectiveWeight());
            statement.setString(7, selection.tieBreak());
            statement.setInt(8, rank);
            statement.executeUpdate();
        }
    }

    private void rollbackQuietly() {
        try {
            connection.rollback();
        } catch (SQLException ignored) {
            // The original failure is the one worth reporting.
        }
    }

    private void restoreAutoCommit(boolean previousAutoCommit) {
        try {
            connection.setAutoCommit(previousAutoCommit);
        } catch (SQLException ignored) {
            // Connection is being discarded by the caller on this path.
        }
    }

    /** Immutable header for a retrieval run. */
    public record RetrievalRunRecord(
            String runId,
            String queryText,
            String status,
            String failedSlotId,
            Instant startedAt,
            Instant completedAt) {

        public static final String STATUS_COMPLETED = "COMPLETED";
        public static final String STATUS_DEGRADED = "DEGRADED";

        public RetrievalRunRecord {
            Objects.requireNonNull(runId, "runId");
            Objects.requireNonNull(queryText, "queryText");
            Objects.requireNonNull(status, "status");
            Objects.requireNonNull(startedAt, "startedAt");
            if (!STATUS_COMPLETED.equals(status) && !STATUS_DEGRADED.equals(status)) {
                throw new IllegalArgumentException("Unknown run status: " + status);
            }
            if (STATUS_DEGRADED.equals(status) && failedSlotId == null) {
                throw new IllegalArgumentException("Degraded run requires a failed slot id");
            }
            if (STATUS_COMPLETED.equals(status) && failedSlotId != null) {
                throw new IllegalArgumentException("Completed run must not carry a failed slot id");
            }
        }

        public static RetrievalRunRecord completed(
                String runId, String queryText, Instant startedAt, Instant completedAt) {
            return new RetrievalRunRecord(
                    runId, queryText, STATUS_COMPLETED, null, startedAt, completedAt);
        }

        public static RetrievalRunRecord degraded(
                String runId,
                String queryText,
                String failedSlotId,
                Instant startedAt,
                Instant completedAt) {
            return new RetrievalRunRecord(
                    runId, queryText, STATUS_DEGRADED, failedSlotId, startedAt, completedAt);
        }
    }
}
