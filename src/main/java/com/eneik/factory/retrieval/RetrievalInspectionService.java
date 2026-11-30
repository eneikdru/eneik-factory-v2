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
 * Read-only inspection of stored retrieval runs.
 *
 * <p>Exposes the ranked slots of a single run (with effective weights and the
 * tie-break description) and a bounded, stably-sorted run history. This service
 * performs no writes and owns no schema; it reads the tables written by
 * {@link RetrievalTelemetryRepository}.
 */
public class RetrievalInspectionService {

    /** Upper bound on the history page size, so a caller cannot request unbounded rows. */
    public static final int MAX_HISTORY_LIMIT = 200;

    private final DataSource dataSource;
    private final RetrievalTelemetryRepository repository;

    public RetrievalInspectionService(DataSource dataSource, RetrievalTelemetryRepository repository) {
        this.dataSource = dataSource;
        this.repository = repository;
    }

    /**
     * Returns the ranked slots of a run together with its tie-break description.
     *
     * @throws RetrievalRunNotFoundException when the run id does not exist
     */
    public RetrievalRunInspection inspect(long runId) {
        RunHeader header = loadHeader(runId);
        List<RetrievalSelection> selections = repository.findSelectionsByRunId(runId);
        return new RetrievalRunInspection(
                header.runId(),
                header.runKey(),
                header.tieBreak(),
                header.status(),
                header.createdAt(),
                selections);
    }

    /**
     * Returns at most {@code limit} runs, newest first, with a stable secondary
     * sort on run id so equal timestamps never reorder between calls.
     */
    public List<RetrievalRunSummary> history(int limit) {
        int bounded = Math.max(1, Math.min(limit, MAX_HISTORY_LIMIT));
        String sql = "SELECT id, run_key, tie_break, created_at FROM retrieval_run "
                + "ORDER BY created_at DESC, id DESC LIMIT ?";
        List<RetrievalRunSummary> result = new ArrayList<>();
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setInt(1, bounded);
            try (ResultSet resultSet = statement.executeQuery()) {
                while (resultSet.next()) {
                    result.add(new RetrievalRunSummary(
                            resultSet.getLong("id"),
                            resultSet.getString("run_key"),
                            resultSet.getString("tie_break"),
                            toInstant(resultSet.getTimestamp("created_at"))));
                }
            }
        } catch (SQLException e) {
            throw new RetrievalTelemetryException("failed to read retrieval run history", e);
        }
        return result;
    }

    private RunHeader loadHeader(long runId) {
        String sql = "SELECT id, run_key, tie_break, status, created_at FROM retrieval_run WHERE id = ?";
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, runId);
            try (ResultSet resultSet = statement.executeQuery()) {
                if (!resultSet.next()) {
                    throw new RetrievalRunNotFoundException(runId);
                }
                return new RunHeader(
                        resultSet.getLong("id"),
                        resultSet.getString("run_key"),
                        resultSet.getString("tie_break"),
                        resultSet.getString("status"),
                        toInstant(resultSet.getTimestamp("created_at")));
            }
        } catch (SQLException e) {
            throw new RetrievalTelemetryException("failed to read retrieval run " + runId, e);
        }
    }

    private static Instant toInstant(Timestamp timestamp) {
        return timestamp == null ? null : timestamp.toInstant();
    }

    private record RunHeader(long runId, String runKey, String tieBreak, String status, Instant createdAt) {
    }
}
