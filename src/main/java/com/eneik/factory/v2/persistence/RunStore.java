package com.eneik.factory.v2.persistence;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import javax.sql.DataSource;

/**
 * Durable store for run state and stage-transition history.
 *
 * <p>Every stage transition is written in a single transaction together with the
 * guarded advance of the run's last successful stage. The advance uses
 * {@code UPDATE ... WHERE id = ? AND status = ?} so a concurrent writer cannot
 * silently overwrite a newer state (compare-and-swap, no lost update).
 */
public final class RunStore {

    public enum RunStatus {
        PENDING, RUNNING, SUCCEEDED, FAILED, STALLED
    }

    public enum StageOutcome {
        STARTED, SUCCEEDED, FAILED, SKIPPED
    }

    /** Result of a compare-and-swap attempt on a run row. */
    public enum CasResult {
        APPLIED, CONFLICT, NOT_FOUND
    }

    private final DataSource dataSource;

    public RunStore(DataSource dataSource) {
        this.dataSource = Objects.requireNonNull(dataSource, "dataSource");
    }

    /** Creates a run in PENDING state. Idempotent on the run id. */
    public void createRun(UUID runId, Instant now) throws SQLException {
        String sql = "INSERT INTO run (id, status, attempt, created_at, updated_at) "
                + "VALUES (?, 'PENDING', 0, ?, ?) ON CONFLICT (id) DO NOTHING";
        try (Connection c = dataSource.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setObject(1, runId);
            ps.setTimestamp(2, Timestamp.from(now));
            ps.setTimestamp(3, Timestamp.from(now));
            ps.executeUpdate();
        }
    }

    /**
     * Records a stage transition and, when the outcome is SUCCEEDED, advances the
     * run's last successful stage in the same transaction.
     *
     * @return true when the transition was newly recorded, false when an identical
     *     (run, stage, attempt) transition already existed (idempotent replay).
     */
    public boolean recordTransition(
            UUID runId,
            String stage,
            int attempt,
            StageOutcome outcome,
            Duration duration,
            Instant recordedAt) throws SQLException {
        Objects.requireNonNull(runId, "runId");
        Objects.requireNonNull(stage, "stage");
        Objects.requireNonNull(outcome, "outcome");
        Objects.requireNonNull(duration, "duration");
        Objects.requireNonNull(recordedAt, "recordedAt");

        String insert = "INSERT INTO stage_transition "
                + "(run_id, stage, attempt, outcome, duration_millis, recorded_at) "
                + "VALUES (?, ?, ?, ?, ?, ?) "
                + "ON CONFLICT (run_id, stage, attempt) DO NOTHING";
        String advance = "UPDATE run SET last_success_stage = ?, current_stage = ?, "
                + "updated_at = ? WHERE id = ? AND status = 'RUNNING'";

        try (Connection c = dataSource.getConnection()) {
            boolean previousAutoCommit = c.getAutoCommit();
            c.setAutoCommit(false);
            try {
                int inserted;
                try (PreparedStatement ps = c.prepareStatement(insert)) {
                    ps.setObject(1, runId);
                    ps.setString(2, stage);
                    ps.setInt(3, attempt);
                    ps.setString(4, outcome.name());
                    ps.setLong(5, duration.toMillis());
                    ps.setTimestamp(6, Timestamp.from(recordedAt));
                    inserted = ps.executeUpdate();
                }
                if (inserted == 0) {
                    c.rollback();
                    return false;
                }
                if (outcome == StageOutcome.SUCCEEDED) {
                    try (PreparedStatement ps = c.prepareStatement(advance)) {
                        ps.setString(1, stage);
                        ps.setString(2, stage);
                        ps.setTimestamp(3, Timestamp.from(recordedAt));
                        ps.setObject(4, runId);
                        ps.executeUpdate();
                    }
                }
                c.commit();
                return true;
            } catch (SQLException e) {
                c.rollback();
                throw e;
            } finally {
                c.setAutoCommit(previousAutoCommit);
            }
        }
    }

    /** Compare-and-swap status transition. Never a plain read-then-save. */
    public CasResult transitionStatus(
            UUID runId, RunStatus expected, RunStatus next, Instant now) throws SQLException {
        String sql = "UPDATE run SET status = ?, updated_at = ? "
                + "WHERE id = ? AND status = ?";
        try (Connection c = dataSource.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, next.name());
            ps.setTimestamp(2, Timestamp.from(now));
            ps.setObject(3, runId);
            ps.setString(4, expected.name());
            int updated = ps.executeUpdate();
            if (updated == 1) {
                return CasResult.APPLIED;
            }
            return exists(c, runId) ? CasResult.CONFLICT : CasResult.NOT_FOUND;
        }
    }

    /** Marks a run failed with a stall reason, guarded on the RUNNING state. */
    public CasResult markStalled(UUID runId, Instant now) throws SQLException {
        String sql = "UPDATE run SET status = 'STALLED', failure_reason = 'STALL_TIMEOUT', "
                + "updated_at = ? WHERE id = ? AND status = 'RUNNING'";
        try (Connection c = dataSource.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setTimestamp(1, Timestamp.from(now));
            ps.setObject(2, runId);
            int updated = ps.executeUpdate();
            if (updated == 1) {
                return CasResult.APPLIED;
            }
            return exists(c, runId) ? CasResult.CONFLICT : CasResult.NOT_FOUND;
        }
    }

    /** Records a heartbeat for stall detection. */
    public void heartbeat(UUID runId, Instant now) throws SQLException {
        String sql = "UPDATE run SET last_heartbeat_at = ?, updated_at = ? "
                + "WHERE id = ? AND status = 'RUNNING'";
        try (Connection c = dataSource.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setTimestamp(1, Timestamp.from(now));
            ps.setTimestamp(2, Timestamp.from(now));
            ps.setObject(3, runId);
            ps.executeUpdate();
        }
    }

    /** Returns the last successfully completed stage, used to resume a run. */
    public Optional<String> lastSuccessfulStage(UUID runId) throws SQLException {
        String sql = "SELECT last_success_stage FROM run WHERE id = ?";
        try (Connection c = dataSource.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setObject(1, runId);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return Optional.empty();
                }
                return Optional.ofNullable(rs.getString(1));
            }
        }
    }

    private static boolean exists(Connection c, UUID runId) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("SELECT 1 FROM run WHERE id = ?")) {
            ps.setObject(1, runId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        }
    }
}
