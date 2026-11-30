package com.eneik.factory.retrieval;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import javax.sql.DataSource;

/**
 * Persistence for retrieval telemetry: every selection of a retrieval run is
 * stored with its effective weight and the tie-break that was applied, so
 * later calibration and A/B comparison have real evidence to work from.
 *
 * <p>All writes are single-statement inserts inside one transaction per run;
 * a failed slot load is recorded as a degraded run, never as a failed one.</p>
 */
public class RetrievalTelemetryRepository {

    private static final String INSERT_RUN =
            "INSERT INTO retrieval_run (run_id, started_at, degraded, failed_slot_id) "
                    + "VALUES (?, ?, ?, ?)";

    private static final String INSERT_SELECTION =
            "INSERT INTO retrieval_selection "
                    + "(run_id, slot_id, effective_weight, tie_break, selection_rank) "
                    + "VALUES (?, ?, ?, ?, ?)";

    private static final String SELECT_BY_RUN =
            "SELECT run_id, slot_id, effective_weight, tie_break, degraded, failed_slot_id "
                    + "FROM retrieval_selection s "
                    + "JOIN retrieval_run r ON r.run_id = s.run_id "
                    + "WHERE s.run_id = ? "
                    + "ORDER BY s.effective_weight DESC, s.selection_rank ASC";

    private static final String PURGE_OLDER_THAN =
            "DELETE FROM retrieval_selection WHERE run_id IN "
                    + "(SELECT run_id FROM retrieval_run WHERE started_at < ?)";

    private static final String PURGE_RUNS_OLDER_THAN =
            "DELETE FROM retrieval_run WHERE started_at < ?";

    private final DataSource dataSource;

    public RetrievalTelemetryRepository(DataSource dataSource) {
        this.dataSource = Objects.requireNonNull(dataSource, "dataSource");
    }

    /**
     * Records a completed retrieval run together with all of its selections.
     * Selections are written in the order supplied; that order is persisted as
     * {@code selection_rank} so ties on weight remain reproducible.
     */
    public void recordRun(String runId, Instant startedAt, List<RetrievalSelection> selections)
            throws RetrievalTelemetryException {
        Objects.requireNonNull(runId, "runId");
        Objects.requireNonNull(startedAt, "startedAt");
        Objects.requireNonNull(selections, "selections");

        boolean degraded = false;
        String failedSlotId = null;
        for (RetrievalSelection selection : selections) {
            if (selection.degraded()) {
                degraded = true;
                failedSlotId = selection.failedSlotId();
                break;
            }
        }

        try (Connection connection = dataSource.getConnection()) {
            boolean previousAutoCommit = connection.getAutoCommit();
            connection.setAutoCommit(false);
            try {
                try (PreparedStatement runStatement = connection.prepareStatement(INSERT_RUN)) {
                    runStatement.setString(1, runId);
                    runStatement.setTimestamp(2, Timestamp.from(startedAt));
                    runStatement.setBoolean(3, degraded);
                    runStatement.setString(4, failedSlotId);
                    runStatement.executeUpdate();
                }

                try (PreparedStatement selectionStatement =
                             connection.prepareStatement(INSERT_SELECTION)) {
                    int rank = 0;
                    for (RetrievalSelection selection : selections) {
                        selectionStatement.setString(1, selection.runId());
                        selectionStatement.setString(2, selection.slotId());
                        selectionStatement.setDouble(3, selection.effectiveWeight());
                        selectionStatement.setString(4, selection.tieBreak());
                        selectionStatement.setInt(5, rank++);
                        selectionStatement.addBatch();
                    }
                    selectionStatement.executeBatch();
                }

                connection.commit();
            } catch (SQLException failure) {
                connection.rollback();
                throw failure;
            } finally {
                connection.setAutoCommit(previousAutoCommit);
            }
        } catch (SQLException failure) {
            throw new RetrievalTelemetryException(
                    "Failed to record retrieval run " + runId, failure);
        }
    }

    /** Returns all selections for a run, ordered by effective weight descending. */
    public List<RetrievalSelection> findByRunId(String runId) throws RetrievalTelemetryException {
        Objects.requireNonNull(runId, "runId");
        List<RetrievalSelection> result = new ArrayList<>();
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(SELECT_BY_RUN)) {
            statement.setString(1, runId);
            try (ResultSet rows = statement.executeQuery()) {
                while (rows.next()) {
                    result.add(new RetrievalSelection(
                            rows.getString("run_id"),
                            rows.getString("slot_id"),
                            rows.getDouble("effective_weight"),
                            rows.getString("tie_break"),
                            rows.getBoolean("degraded"),
                            rows.getString("failed_slot_id")));
                }
            }
        } catch (SQLException failure) {
            throw new RetrievalTelemetryException(
                    "Failed to read retrieval run " + runId, failure);
        }
        return result;
    }

    /**
     * Purges runs older than the retention window. Selections are removed first
     * so the foreign key from selection to run is never violated.
     */
    public int purgeOlderThan(Instant cutoff) throws RetrievalTelemetryException {
        Objects.requireNonNull(cutoff, "cutoff");
        try (Connection connection = dataSource.getConnection()) {
            boolean previousAutoCommit = connection.getAutoCommit();
            connection.setAutoCommit(false);
            try {
                try (PreparedStatement selections =
                             connection.prepareStatement(PURGE_OLDER_THAN)) {
                    selections.setTimestamp(1, Timestamp.from(cutoff));
                    selections.executeUpdate();
                }
                int purgedRuns;
                try (PreparedStatement runs =
                             connection.prepareStatement(PURGE_RUNS_OLDER_THAN)) {
                    runs.setTimestamp(1, Timestamp.from(cutoff));
                    purgedRuns = runs.executeUpdate();
                }
                connection.commit();
                return purgedRuns;
            } catch (SQLException failure) {
                connection.rollback();
                throw failure;
            } finally {
                connection.setAutoCommit(previousAutoCommit);
            }
        } catch (SQLException failure) {
            throw new RetrievalTelemetryException(
                    "Failed to purge retrieval runs older than " + cutoff, failure);
        }
    }
}
