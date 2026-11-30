package com.eneik.factory.retrieval;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import javax.sql.DataSource;

/**
 * Read model for retrieval inspection: given a run id, returns the ranked slots
 * with their effective weights and the tie-break rule that was applied.
 *
 * <p>Contract:</p>
 * <ul>
 *   <li>Slots are ordered by effective weight descending, ties broken by slot id
 *       ascending, so the ordering is total and stable across calls.</li>
 *   <li>An unknown run id yields {@link RetrievalRunNotFoundException}, which the
 *       API boundary maps to a 404-range response.</li>
 *   <li>The history query returns at most {@code limit} runs, newest first, with
 *       run id as the deterministic tie-break.</li>
 * </ul>
 */
public class RetrievalInspectionService {

    /** Upper bound for the history limit so a caller cannot request unbounded rows. */
    public static final int MAX_HISTORY_LIMIT = 200;

    private final DataSource dataSource;

    public RetrievalInspectionService(DataSource dataSource) {
        this.dataSource = Objects.requireNonNull(dataSource, "dataSource");
    }

    /**
     * Returns the ranked slots of one retrieval run.
     *
     * @throws RetrievalRunNotFoundException when no run with the given id exists
     */
    public RetrievalRunView inspect(long runId) {
        try (Connection connection = dataSource.getConnection()) {
            RunHeader header = readRunHeader(connection, runId);
            if (header == null) {
                throw new RetrievalRunNotFoundException(runId);
            }
            List<RetrievalSelection> selections = readSelections(connection, runId);
            return new RetrievalRunView(
                    header.runId(),
                    header.runKey(),
                    header.status(),
                    header.tieBreak(),
                    header.degradedReason(),
                    selections);
        } catch (SQLException e) {
            throw new RetrievalTelemetryException("failed to inspect retrieval run " + runId, e);
        }
    }

    /**
     * Returns the most recent runs, newest first, capped at {@code limit}.
     *
     * @param limit maximum number of runs to return; clamped to
     *              {@code [1, MAX_HISTORY_LIMIT]}
     */
    public List<RetrievalRunSummary> history(int limit) {
        int effectiveLimit = Math.max(1, Math.min(limit, MAX_HISTORY_LIMIT));
        String sql = "SELECT id, run_key, status, tie_break, degraded_reason, created_at "
                + "FROM retrieval_run ORDER BY created_at DESC, id DESC LIMIT ?";
        List<RetrievalRunSummary> result = new ArrayList<>();
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setInt(1, effectiveLimit);
            try (ResultSet resultSet = statement.executeQuery()) {
                while (resultSet.next()) {
                    result.add(new RetrievalRunSummary(
                            resultSet.getLong("id"),
                            resultSet.getString("run_key"),
                            resultSet.getString("status"),
                            resultSet.getString("tie_break"),
                            resultSet.getString("degraded_reason"),
                            resultSet.getTimestamp("created_at").toInstant()));
                }
            }
        } catch (SQLException e) {
            throw new RetrievalTelemetryException("failed to read retrieval run history", e);
        }
        return result;
    }

    private RunHeader readRunHeader(Connection connection, long runId) throws SQLException {
        String sql = "SELECT id, run_key, status, tie_break, degraded_reason "
                + "FROM retrieval_run WHERE id = ?";
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, runId);
            try (ResultSet resultSet = statement.executeQuery()) {
                if (!resultSet.next()) {
                    return null;
                }
                return new RunHeader(
                        resultSet.getLong("id"),
                        resultSet.getString("run_key"),
                        resultSet.getString("status"),
                        resultSet.getString("tie_break"),
                        resultSet.getString("degraded_reason"));
            }
        }
    }

    private List<RetrievalSelection> readSelections(Connection connection, long runId)
            throws SQLException {
        String sql = "SELECT slot_id, effective_weight, selected, failure_reason "
                + "FROM retrieval_selection WHERE run_id = ? "
                + "ORDER BY effective_weight DESC, slot_id ASC";
        List<RetrievalSelection> result = new ArrayList<>();
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, runId);
            try (ResultSet resultSet = statement.executeQuery()) {
                while (resultSet.next()) {
                    result.add(new RetrievalSelection(
                            resultSet.getString("slot_id"),
                            resultSet.getDouble("effective_weight"),
                            resultSet.getBoolean("selected"),
                            resultSet.getString("failure_reason")));
                }
            }
        }
        return result;
    }

    private record RunHeader(long runId,
                             String runKey,
                             String status,
                             String tieBreak,
                             String degradedReason) {
    }
}
