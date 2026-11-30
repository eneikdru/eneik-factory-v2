package com.eneik.retrieval.audit;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Persists retrieval decisions for audit and calibration.
 *
 * <p>Invariants enforced here:
 * <ul>
 *   <li>A run is finalized with an atomically-guarded update
 *       ({@code WHERE status = 'RUNNING'}), so a concurrent writer cannot
 *       resurrect a run that already finished.</li>
 *   <li>A failed slot load marks the run DEGRADED, never FAILED.</li>
 *   <li>Selections are read back in descending effective-weight order.</li>
 *   <li>Retention purge deletes only runs older than the window; the
 *       ON DELETE CASCADE foreign key keeps newer runs referentially intact.</li>
 * </ul>
 */
public final class RetrievalAuditRepository {

    public static final String STATUS_RUNNING = "RUNNING";
    public static final String STATUS_COMPLETED = "COMPLETED";
    public static final String STATUS_DEGRADED = "DEGRADED";

    private final Connection connection;
    private final Clock clock;

    public RetrievalAuditRepository(Connection connection, Clock clock) {
        this.connection = Objects.requireNonNull(connection, "connection");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /** Opens a run row in RUNNING state. */
    public void startRun(String runId, String queryText) throws SQLException {
        Objects.requireNonNull(runId, "runId");
        Objects.requireNonNull(queryText, "queryText");
        String sql = "INSERT INTO retrieval_run "
                + "(run_id, query_text, status, degraded, started_at) "
                + "VALUES (?, ?, ?, FALSE, ?)";
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setString(1, runId);
            ps.setString(2, queryText);
            ps.setString(3, STATUS_RUNNING);
            ps.setTimestamp(4, Timestamp.from(clock.instant()));
            ps.executeUpdate();
        }
    }

    /** Records one selected slot with its effective weight and rank. */
    public void recordSelection(
            long selectionId,
            String runId,
            String slotId,
            double effectiveWeight,
            int rankPosition,
            String tieBreak) throws SQLException {
        Objects.requireNonNull(runId, "runId");
        Objects.requireNonNull(slotId, "slotId");
        String sql = "INSERT INTO retrieval_selection "
                + "(selection_id, run_id, slot_id, effective_weight, rank_position, tie_break, created_at) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?)";
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setLong(1, selectionId);
            ps.setString(2, runId);
            ps.setString(3, slotId);
            ps.setDouble(4, effectiveWeight);
            ps.setInt(5, rankPosition);
            ps.setString(6, tieBreak);
            ps.setTimestamp(7, Timestamp.from(clock.instant()));
            ps.executeUpdate();
        }
    }

    /**
     * Finalizes a run. A non-null {@code failedSlotId} marks the run DEGRADED
     * instead of COMPLETED. Returns {@code true} only if this call performed
     * the transition (guarded update), {@code false} if the run was already
     * finalized by someone else.
     */
    public boolean finishRun(String runId, String failedSlotId, String tieBreak) throws SQLException {
        Objects.requireNonNull(runId, "runId");
        String targetStatus = failedSlotId == null ? STATUS_COMPLETED : STATUS_DEGRADED;
        boolean degraded = failedSlotId != null;
        String sql = "UPDATE retrieval_run "
                + "SET status = ?, degraded = ?, failed_slot_id = ?, tie_break = ?, completed_at = ? "
                + "WHERE run_id = ? AND status = ?";
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setString(1, targetStatus);
            ps.setBoolean(2, degraded);
            ps.setString(3, failedSlotId);
            ps.setString(4, tieBreak);
            ps.setTimestamp(5, Timestamp.from(clock.instant()));
            ps.setString(6, runId);
            ps.setString(7, STATUS_RUNNING);
            return ps.executeUpdate() == 1;
        }
    }

    /** Returns all selections for a run, ordered by effective weight descending. */
    public List<Selection> selectionsForRun(String runId) throws SQLException {
        Objects.requireNonNull(runId, "runId");
        String sql = "SELECT slot_id, effective_weight, rank_position, tie_break "
                + "FROM retrieval_selection WHERE run_id = ? "
                + "ORDER BY effective_weight DESC, rank_position ASC";
        List<Selection> result = new ArrayList<>();
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setString(1, runId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    result.add(new Selection(
                            rs.getString("slot_id"),
                            rs.getDouble("effective_weight"),
                            rs.getInt("rank_position"),
                            rs.getString("tie_break")));
                }
            }
        }
        return result;
    }

    /**
     * Purges runs whose {@code started_at} is older than {@code retention}.
     * Selections of purged runs are removed by the ON DELETE CASCADE foreign
     * key; selections of newer runs are untouched.
     */
    public int purgeOlderThan(Duration retention) throws SQLException {
        Objects.requireNonNull(retention, "retention");
        Instant cutoff = clock.instant().minus(retention);
        String sql = "DELETE FROM retrieval_run WHERE started_at < ?";
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setTimestamp(1, Timestamp.from(cutoff));
            return ps.executeUpdate();
        }
    }

    /** Immutable projection of one stored selection. */
    public static final class Selection {
        private final String slotId;
        private final double effectiveWeight;
        private final int rankPosition;
        private final String tieBreak;

        public Selection(String slotId, double effectiveWeight, int rankPosition, String tieBreak) {
            this.slotId = slotId;
            this.effectiveWeight = effectiveWeight;
            this.rankPosition = rankPosition;
            this.tieBreak = tieBreak;
        }

        public String slotId() {
            return slotId;
        }

        public double effectiveWeight() {
            return effectiveWeight;
        }

        public int rankPosition() {
            return rankPosition;
        }

        public String tieBreak() {
            return tieBreak;
        }
    }
}
