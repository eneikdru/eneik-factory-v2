package com.eneik.production.retrieval;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Persists retrieval decisions for audit, calibration and A/B comparison.
 *
 * <p>Implemented against plain JDBC so it compiles without additional
 * framework dependencies. Callers own the {@link Connection} lifecycle and
 * transaction boundaries.</p>
 */
public class RetrievalDecisionRepository {

    private static final String INSERT_RUN =
            "INSERT INTO retrieval_run "
            + "(run_id, query_hash, tie_break, degraded, failed_slot_id) "
            + "VALUES (?, ?, ?, ?, ?)";

    private static final String INSERT_SELECTION =
            "INSERT INTO retrieval_selection "
            + "(run_id, slot_id, effective_weight, rank_position) "
            + "VALUES (?, ?, ?, ?)";

    private static final String SELECT_BY_RUN =
            "SELECT run_id, slot_id, effective_weight, rank_position "
            + "FROM retrieval_selection WHERE run_id = ? "
            + "ORDER BY effective_weight DESC, rank_position ASC";

    private static final String DELETE_OLD_RUNS =
            "DELETE FROM retrieval_run WHERE created_at < ?";

    /**
     * Stores a completed retrieval run together with its selections.
     *
     * @param run        run metadata, never {@code null}
     * @param selections selected slots, may be empty but never {@code null}
     */
    public void save(Connection connection, RetrievalRun run, List<RetrievalSelection> selections)
            throws SQLException {
        Objects.requireNonNull(connection, "connection");
        Objects.requireNonNull(run, "run");
        Objects.requireNonNull(selections, "selections");

        try (PreparedStatement statement = connection.prepareStatement(INSERT_RUN)) {
            statement.setString(1, run.runId());
            statement.setString(2, run.queryHash());
            statement.setString(3, run.tieBreak());
            statement.setBoolean(4, run.degraded());
            statement.setString(5, run.failedSlotId());
            statement.executeUpdate();
        }

        try (PreparedStatement statement = connection.prepareStatement(INSERT_SELECTION)) {
            int position = 0;
            for (RetrievalSelection selection : selections) {
                statement.setString(1, run.runId());
                statement.setString(2, selection.slotId());
                statement.setDouble(3, selection.effectiveWeight());
                statement.setInt(4, position++);
                statement.addBatch();
            }
            statement.executeBatch();
        }
    }

    /**
     * Returns all selections for a run in descending effective-weight order.
     */
    public List<RetrievalSelection> findByRunId(Connection connection, String runId)
            throws SQLException {
        Objects.requireNonNull(connection, "connection");
        Objects.requireNonNull(runId, "runId");

        List<RetrievalSelection> result = new ArrayList<>();
        try (PreparedStatement statement = connection.prepareStatement(SELECT_BY_RUN)) {
            statement.setString(1, runId);
            try (ResultSet rows = statement.executeQuery()) {
                while (rows.next()) {
                    result.add(new RetrievalSelection(
                            rows.getString("slot_id"),
                            rows.getDouble("effective_weight")));
                }
            }
        }
        return result;
    }

    /**
     * Purges runs older than the given cutoff. Selections are removed by the
     * foreign key's ON DELETE CASCADE, so newer runs keep referential integrity.
     *
     * @return number of purged runs
     */
    public int purgeOlderThan(Connection connection, java.sql.Timestamp cutoff)
            throws SQLException {
        Objects.requireNonNull(connection, "connection");
        Objects.requireNonNull(cutoff, "cutoff");

        try (PreparedStatement statement = connection.prepareStatement(DELETE_OLD_RUNS)) {
            statement.setTimestamp(1, cutoff);
            return statement.executeUpdate();
        }
    }
}
