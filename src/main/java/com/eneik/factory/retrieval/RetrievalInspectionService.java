package com.eneik.factory.retrieval;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import javax.sql.DataSource;

/**
 * Read-side service for retrieval inspection: fetches a run's ranked slots with
 * weights and tie-break description, and lists recent runs with a bounded,
 * stable sort.
 *
 * <p>Read-only by construction: it never writes to {@code retrieval_run} or
 * {@code retrieval_selection}. All SQL failures are surfaced as
 * {@link RetrievalTelemetryException} with the run context preserved; nothing is
 * swallowed.
 */
public class RetrievalInspectionService {

    /** Hard upper bound on history page size, so a caller cannot request unbounded rows. */
    public static final int MAX_HISTORY_LIMIT = 200;

    /** Default history page size when the caller does not supply a limit. */
    public static final int DEFAULT_HISTORY_LIMIT = 20;

    private final DataSource dataSource;

    public RetrievalInspectionService(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    /**
     * Returns the ranked slots and tie-break description for a run.
     *
     * @param runId the run id to inspect
     * @return the inspection payload
     * @throws RetrievalRunNotFoundException when no run with that id exists
     */
    public RetrievalRunInspection inspectRun(long runId) {
        try (Connection connection = dataSource.getConnection()) {
            RetrievalRunInspection header = readRunHeader(connection, runId);
            if (header == null) {
                throw new RetrievalRunNotFoundException(runId);
            }
            List<RetrievalSlotView> slots = readRankedSlots(connection, runId);
            return new RetrievalRunInspection(
                    header.runId(),
                    header.runKey(),
                    header.status(),
                    header.tieBreak(),
                    header.degradedReason(),
                    header.createdAt(),
                    slots);
        } catch (SQLException e) {
            throw new RetrievalTelemetryException("failed to inspect retrieval run " + runId, e);
        }
    }

    /**
     * Returns recent runs, newest first, with a total and therefore stable sort
     * on {@code (created_at DESC, id DESC)}.
     *
     * @param limit requested page size; clamped to [1, {@link #MAX_HISTORY_LIMIT}]
     * @return at most {@code limit} runs
     */
    public List<RetrievalRunSummary> recentRuns(int limit) {
        int effectiveLimit = clampLimit(limit);
        String sql = "SELECT id, run_key, status, created_at "
                + "FROM retrieval_run "
                + "ORDER BY created_at DESC, id DESC "
                + "LIMIT ?";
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
                            toInstant(resultSet.getTimestamp("created_at"))));
                }
            }
        } catch (SQLException e) {
            throw new RetrievalTelemetryException("failed to list retrieval runs", e);
        }
        return result;
    }

    /**
     * Clamps a requested history limit into the supported range. A non-positive
     * request falls back to the default page size rather than returning nothing.
     */
    public static int clampLimit(int limit) {
        if (limit <= 0) {
            return DEFAULT_HISTORY_LIMIT;
        }
        return Math.min(limit, MAX_HISTORY_LIMIT);
    }

    private RetrievalRunInspection readRunHeader(Connection connection, long runId) throws SQLException {
        String sql = "SELECT id, run_key, status, tie_break, degraded_reason, created_at "
                + "FROM retrieval_run WHERE id = ?";
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, runId);
            try (ResultSet resultSet = statement.executeQuery()) {
                if (!resultSet.next()) {
                    return null;
                }
                return new RetrievalRunInspection(
                        resultSet.getLong("id"),
                        resultSet.getString("run_key"),
                        resultSet.getString("status"),
                        resultSet.getString("tie_break"),
                        resultSet.getString("degraded_reason"),
                        toInstant(resultSet.getTimestamp("created_at")),
                        List.of());
            }
        }
    }

    private List<RetrievalSlotView> readRankedSlots(Connection connection, long runId) throws SQLException {
        String sql = "SELECT slot_id, effective_weight, selected, failure_reason "
                + "FROM retrieval_selection WHERE run_id = ? "
                + "ORDER BY effective_weight DESC, slot_id ASC";
        List<RetrievalSlotView> slots = new ArrayList<>();
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, runId);
            try (ResultSet resultSet = statement.executeQuery()) {
                int rank = 1;
                while (resultSet.next()) {
                    slots.add(new RetrievalSlotView(
                            rank++,
                            resultSet.getString("slot_id"),
                            resultSet.getDouble("effective_weight"),
                            resultSet.getBoolean("selected"),
                            resultSet.getString("failure_reason")));
                }
            }
        }
        return slots;
    }

    private static Instant toInstant(Timestamp timestamp) {
        return timestamp == null ? null : timestamp.toInstant();
    }
}
