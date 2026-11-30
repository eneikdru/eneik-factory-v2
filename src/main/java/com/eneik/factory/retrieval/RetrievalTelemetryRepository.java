package com.eneik.factory.retrieval;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Persists retrieval decisions for audit and calibration.
 *
 * <p>Writes one {@code retrieval_run} row per run and one {@code retrieval_selection}
 * row per selected slot. A failed slot load marks the run degraded rather than failed,
 * recording the failed slot id.</p>
 */
public class RetrievalTelemetryRepository {

    private final Connection connection;

    public RetrievalTelemetryRepository(Connection connection) {
        this.connection = Objects.requireNonNull(connection, "connection");
    }

    /**
     * Records a completed retrieval run with its selections.
     *
     * @param runId      unique run identifier
     * @param queryText  the query text (may be null)
     * @param selections ordered selections for the run
     */
    public void recordRun(String runId, String queryText, List<RetrievalSelection> selections) {
        recordRun(runId, queryText, selections, null);
    }

    /**
     * Records a retrieval run, optionally degraded by a failed slot load.
     *
     * @param runId         unique run identifier
     * @param queryText     the query text (may be null)
     * @param selections    ordered selections for the run
     * @param failedSlotId  the slot id whose load failed, or null if none
     */
    public void recordRun(String runId, String queryText, List<RetrievalSelection> selections, String failedSlotId) {
        Objects.requireNonNull(runId, "runId");
        Objects.requireNonNull(selections, "selections");
        boolean degraded = failedSlotId != null;
        try {
            connection.setAutoCommit(false);
            try (PreparedStatement runStmt = connection.prepareStatement(
                    "INSERT INTO retrieval_run (run_id, query_text, degraded, failed_slot_id) VALUES (?, ?, ?, ?)")) {
                runStmt.setString(1, runId);
                runStmt.setString(2, queryText);
                runStmt.setBoolean(3, degraded);
                runStmt.setString(4, failedSlotId);
                runStmt.executeUpdate();
            }
            try (PreparedStatement selStmt = connection.prepareStatement(
                    "INSERT INTO retrieval_selection (run_id, slot_id, effective_weight, tie_break, rank_position) " +
                            "VALUES (?, ?, ?, ?, ?)")) {
                int rank = 0;
                for (RetrievalSelection selection : selections) {
                    selStmt.setString(1, runId);
                    selStmt.setString(2, selection.slotId());
                    selStmt.setBigDecimal(3, selection.effectiveWeight());
                    selStmt.setString(4, selection.tieBreak());
                    selStmt.setInt(5, rank++);
                    selStmt.addBatch();
                }
                selStmt.executeBatch();
            }
            connection.commit();
        } catch (SQLException e) {
            try {
                connection.rollback();
            } catch (SQLException rollbackFailure) {
                e.addSuppressed(rollbackFailure);
            }
            throw new RetrievalTelemetryException("Failed to record retrieval run " + runId, e);
        } finally {
            try {
                connection.setAutoCommit(true);
            } catch (SQLException ignored) {
                // best-effort restore of auto-commit
            }
        }
    }

    /**
     * Returns all selections for a run, ordered by effective weight descending
     * then rank position ascending.
     */
    public List<RetrievalSelection> selectionsForRun(String runId) {
        Objects.requireNonNull(runId, "runId");
        List<RetrievalSelection> result = new ArrayList<>();
        try (PreparedStatement stmt = connection.prepareStatement(
                "SELECT slot_id, effective_weight, tie_break, rank_position " +
                        "FROM retrieval_selection WHERE run_id = ? " +
                        "ORDER BY effective_weight DESC, rank_position ASC")) {
            stmt.setString(1, runId);
            try (ResultSet rs = stmt.executeQuery()) {
                while (rs.next()) {
                    result.add(new RetrievalSelection(
                            rs.getString("slot_id"),
                            rs.getBigDecimal("effective_weight"),
                            rs.getString("tie_break"),
                            rs.getInt("rank_position")));
                }
            }
        } catch (SQLException e) {
            throw new RetrievalTelemetryException("Failed to read selections for run " + runId, e);
        }
        return result;
    }

    /**
     * Purges runs older than the given retention window in days, cascading to selections.
     *
     * @return number of runs purged
     */
    public int purgeOlderThanDays(int retentionDays) {
        if (retentionDays < 0) {
            throw new IllegalArgumentException("retentionDays must be non-negative");
        }
        try (PreparedStatement stmt = connection.prepareStatement(
                "DELETE FROM retrieval_run WHERE created_at < (CURRENT_TIMESTAMP - (? * INTERVAL '1' DAY))")) {
            stmt.setInt(1, retentionDays);
            return stmt.executeUpdate();
        } catch (SQLException e) {
            throw new RetrievalTelemetryException("Failed to purge retrieval runs older than " + retentionDays + " days", e);
        }
    }

    /**
     * Returns the effective weight for a slot in a run, or null if not present.
     */
    public BigDecimal effectiveWeightFor(String runId, String slotId) {
        Objects.requireNonNull(runId, "runId");
        Objects.requireNonNull(slotId, "slotId");
        try (PreparedStatement stmt = connection.prepareStatement(
                "SELECT effective_weight FROM retrieval_selection WHERE run_id = ? AND slot_id = ?")) {
            stmt.setString(1, runId);
            stmt.setString(2, slotId);
            try (ResultSet rs = stmt.executeQuery()) {
                if (rs.next()) {
                    return rs.getBigDecimal("effective_weight");
                }
                return null;
            }
        } catch (SQLException e) {
            throw new RetrievalTelemetryException("Failed to read effective weight for run " + runId + " slot " + slotId, e);
        }
    }
}
