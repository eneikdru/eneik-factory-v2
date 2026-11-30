package com.eneik.factory.persistence;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;

/**
 * JDBC-backed persistence for runs and their stage-transition history.
 *
 * <p>All state-changing writes are single-statement and atomic. Status changes use a
 * compare-and-swap guard ({@code WHERE status = ?}) so a concurrent writer can never
 * silently resurrect or duplicate finished work.</p>
 */
public final class RunRepository {

    private final Connection connection;
    private final Clock clock;

    public RunRepository(Connection connection, Clock clock) {
        this.connection = Objects.requireNonNull(connection, "connection");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /**
     * Creates a run in RUNNING state. Idempotent: a second call for the same id is a no-op.
     */
    public void createRun(String runId) throws SQLException {
        Objects.requireNonNull(runId, "runId");
        Instant now = clock.instant();
        String sql = "INSERT INTO run (id, status, current_stage, last_heartbeat, failure_reason, created_at, updated_at) "
                + "VALUES (?, ?, NULL, ?, NULL, ?, ?) "
                + "ON CONFLICT (id) DO NOTHING";
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setString(1, runId);
            ps.setString(2, RunStatus.RUNNING.name());
            ps.setTimestamp(3, Timestamp.from(now));
            ps.setTimestamp(4, Timestamp.from(now));
            ps.setTimestamp(5, Timestamp.from(now));
            ps.executeUpdate();
        }
    }

    /**
     * Records a stage transition and advances the run's current stage in one atomic write.
     * The transition insert and the run update are committed together by the caller's transaction.
     *
     * @return true if the transition was newly recorded, false if it was already present (idempotent replay).
     */
    public boolean recordTransition(StageTransition transition) throws SQLException {
        Objects.requireNonNull(transition, "transition");
        String insert = "INSERT INTO run_stage_transition (run_id, stage, outcome, duration_ms, recorded_at) "
                + "VALUES (?, ?, ?, ?, ?) "
                + "ON CONFLICT (run_id, stage) DO NOTHING";
        int inserted;
        try (PreparedStatement ps = connection.prepareStatement(insert)) {
            ps.setString(1, transition.runId());
            ps.setString(2, transition.stage());
            ps.setString(3, transition.outcome().name());
            ps.setLong(4, transition.durationMs());
            ps.setTimestamp(5, Timestamp.from(transition.recordedAt()));
            inserted = ps.executeUpdate();
        }
        if (inserted == 0) {
            return false;
        }
        String update = "UPDATE run SET current_stage = ?, last_heartbeat = ?, updated_at = ? "
                + "WHERE id = ? AND status = ?";
        try (PreparedStatement ps = connection.prepareStatement(update)) {
            ps.setString(1, transition.stage());
            ps.setTimestamp(2, Timestamp.from(transition.recordedAt()));
            ps.setTimestamp(3, Timestamp.from(transition.recordedAt()));
            ps.setString(4, transition.runId());
            ps.setString(5, RunStatus.RUNNING.name());
            ps.executeUpdate();
        }
        return true;
    }

    /**
     * Atomically transitions a run from RUNNING to a terminal status.
     *
     * @return true if this call performed the transition, false if the run was already terminal.
     */
    public boolean completeRun(String runId, RunStatus terminalStatus, String failureReason) throws SQLException {
        Objects.requireNonNull(runId, "runId");
        Objects.requireNonNull(terminalStatus, "terminalStatus");
        if (terminalStatus == RunStatus.RUNNING) {
            throw new IllegalArgumentException("terminalStatus must be terminal");
        }
        Instant now = clock.instant();
        String sql = "UPDATE run SET status = ?, failure_reason = ?, updated_at = ? "
                + "WHERE id = ? AND status = ?";
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setString(1, terminalStatus.name());
            ps.setString(2, failureReason);
            ps.setTimestamp(3, Timestamp.from(now));
            ps.setString(4, runId);
            ps.setString(5, RunStatus.RUNNING.name());
            return ps.executeUpdate() == 1;
        }
    }

    /**
     * Returns the last successfully recorded stage for a run, if any.
     */
    public Optional<String> lastSuccessfulStage(String runId) throws SQLException {
        String sql = "SELECT stage FROM run_stage_transition "
                + "WHERE run_id = ? AND outcome = ? "
                + "ORDER BY recorded_at DESC, id DESC LIMIT 1";
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setString(1, runId);
            ps.setString(2, StageOutcome.SUCCEEDED.name());
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(rs.getString(1)) : Optional.empty();
            }
        }
    }

    /**
     * Marks a RUNNING run as FAILED with a stall reason if its last heartbeat is older than the timeout.
     *
     * @return true if the run was marked failed by this call.
     */
    public boolean markStalled(String runId, Duration timeout) throws SQLException {
        Objects.requireNonNull(runId, "runId");
        Objects.requireNonNull(timeout, "timeout");
        Instant cutoff = clock.instant().minus(timeout);
        String sql = "UPDATE run SET status = ?, failure_reason = ?, updated_at = ? "
                + "WHERE id = ? AND status = ? AND last_heartbeat < ?";
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setString(1, RunStatus.FAILED.name());
            ps.setString(2, "stall: no heartbeat within " + timeout);
            ps.setTimestamp(3, Timestamp.from(clock.instant()));
            ps.setString(4, runId);
            ps.setString(5, RunStatus.RUNNING.name());
            ps.setTimestamp(6, Timestamp.from(cutoff));
            return ps.executeUpdate() == 1;
        }
    }
}
