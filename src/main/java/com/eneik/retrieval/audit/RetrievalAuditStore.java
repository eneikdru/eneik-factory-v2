package com.eneik.retrieval.audit;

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
 * JDBC-backed storage for retrieval run audit records.
 *
 * <p>Writes are transactional: the run row and all of its selections are
 * committed together, so a partially written run can never be observed.</p>
 */
public final class RetrievalAuditStore {

    private static final String INSERT_RUN =
            "INSERT INTO retrieval_run "
            + "(run_id, query_text, tie_break, status, failed_slot_id, created_at) "
            + "VALUES (?, ?, ?, ?, ?, ?)";

    private static final String INSERT_SELECTION =
            "INSERT INTO retrieval_selection "
            + "(run_id, slot_id, effective_weight, rank_position) "
            + "VALUES (?, ?, ?, ?)";

    private static final String SELECT_SELECTIONS_BY_RUN =
            "SELECT slot_id, effective_weight, rank_position "
            + "FROM retrieval_selection WHERE run_id = ? "
            + "ORDER BY effective_weight DESC, rank_position ASC";

    private static final String SELECT_RUN =
            "SELECT run_id, query_text, tie_break, status, failed_slot_id, created_at "
            + "FROM retrieval_run WHERE run_id = ?";

    private static final String DELETE_OLD_SELECTIONS =
            "DELETE FROM retrieval_selection WHERE run_id IN "
            + "(SELECT run_id FROM retrieval_run WHERE created_at < ?)";

    private static final String DELETE_OLD_RUNS =
            "DELETE FROM retrieval_run WHERE created_at < ?";

    private final Connection connection;

    public RetrievalAuditStore(Connection connection) {
        this.connection = Objects.requireNonNull(connection, "connection");
    }

    /**
     * Persists a run and its selections atomically.
     */
    public void save(RetrievalRunRecord record) throws SQLException {
        Objects.requireNonNull(record, "record");
        boolean previousAutoCommit = connection.getAutoCommit();
        connection.setAutoCommit(false);
        try {
            try (PreparedStatement runStatement = connection.prepareStatement(INSERT_RUN)) {
                runStatement.setString(1, record.runId());
                runStatement.setString(2, record.queryText());
                runStatement.setString(3, record.tieBreak());
                runStatement.setString(4, record.status().name());
                runStatement.setString(5, record.failedSlotId());
                runStatement.setTimestamp(6, Timestamp.from(record.createdAt()));
                runStatement.executeUpdate();
            }
            try (PreparedStatement selectionStatement =
                         connection.prepareStatement(INSERT_SELECTION)) {
                for (RetrievalSelection selection : record.selections()) {
                    selectionStatement.setString(1, record.runId());
                    selectionStatement.setString(2, selection.slotId());
                    selectionStatement.setDouble(3, selection.effectiveWeight());
                    selectionStatement.setInt(4, selection.rankPosition());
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
    }

    /**
     * Returns all selections of a run in descending effective-weight order,
     * with rank position as the deterministic tie-break.
     */
    public List<RetrievalSelection> selectionsForRun(String runId) throws SQLException {
        Objects.requireNonNull(runId, "runId");
        List<RetrievalSelection> selections = new ArrayList<>();
        try (PreparedStatement statement = connection.prepareStatement(SELECT_SELECTIONS_BY_RUN)) {
            statement.setString(1, runId);
            try (ResultSet rows = statement.executeQuery()) {
                while (rows.next()) {
                    selections.add(new RetrievalSelection(
                            rows.getString("slot_id"),
                            rows.getDouble("effective_weight"),
                            rows.getInt("rank_position")));
                }
            }
        }
        return selections;
    }

    /**
     * Loads a run header without its selections, or {@code null} if absent.
     */
    public RetrievalRunRecord findRun(String runId) throws SQLException {
        Objects.requireNonNull(runId, "runId");
        try (PreparedStatement statement = connection.prepareStatement(SELECT_RUN)) {
            statement.setString(1, runId);
            try (ResultSet rows = statement.executeQuery()) {
                if (!rows.next()) {
                    return null;
                }
                return new RetrievalRunRecord(
                        rows.getString("run_id"),
                        rows.getString("query_text"),
                        rows.getString("tie_break"),
                        RetrievalRunRecord.Status.valueOf(rows.getString("status")),
                        rows.getString("failed_slot_id"),
                        rows.getTimestamp("created_at").toInstant(),
                        selectionsForRun(runId));
            }
        }
    }

    /**
     * Purges runs older than the retention cutoff. Selections are removed
     * first so that newer runs keep their referential integrity regardless of
     * whether the database enforces cascading deletes.
     *
     * @return number of run rows removed
     */
    public int purgeOlderThan(Instant cutoff) throws SQLException {
        Objects.requireNonNull(cutoff, "cutoff");
        boolean previousAutoCommit = connection.getAutoCommit();
        connection.setAutoCommit(false);
        try {
            Timestamp cutoffTimestamp = Timestamp.from(cutoff);
            try (PreparedStatement selections = connection.prepareStatement(DELETE_OLD_SELECTIONS)) {
                selections.setTimestamp(1, cutoffTimestamp);
                selections.executeUpdate();
            }
            int removed;
            try (PreparedStatement runs = connection.prepareStatement(DELETE_OLD_RUNS)) {
                runs.setTimestamp(1, cutoffTimestamp);
                removed = runs.executeUpdate();
            }
            connection.commit();
            return removed;
        } catch (SQLException failure) {
            connection.rollback();
            throw failure;
        } finally {
            connection.setAutoCommit(previousAutoCommit);
        }
    }
}
