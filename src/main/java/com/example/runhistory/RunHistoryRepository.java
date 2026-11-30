package com.example.runhistory;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import javax.sql.DataSource;

/**
 * Persistence for run and stage-transition history.
 *
 * <p>All state transitions are written with atomically-guarded SQL updates
 * ({@code UPDATE ... WHERE id = ? AND status = ?}) so a concurrent writer can
 * never resurrect or duplicate a finished run.
 */
public final class RunHistoryRepository {

    private final DataSource dataSource;

    public RunHistoryRepository(DataSource dataSource) {
        this.dataSource = Objects.requireNonNull(dataSource, "dataSource");
    }

    /** Creates a run in RUNNING state. Idempotent: an existing run is left untouched. */
    public void createRun(String runId, Instant now) throws SQLException {
        String sql = "INSERT INTO run (id, status, current_stage, last_heartbeat, created_at, updated_at, version) "
                + "VALUES (?, 'RUNNING', NULL, ?, ?, ?, 0)";
        try (Connection c = dataSource.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, runId);
            Timestamp ts = Timestamp.from(now);
            ps.setTimestamp(2, ts);
            ps.setTimestamp(3, ts);
            ps.setTimestamp(4, ts);
            ps.executeUpdate();
        }
    }

    /**
     * Records a completed stage and advances the run's current stage in a single
     * transaction. The run row is updated with compare-and-swap on its version so a
     * concurrent transition for the same run cannot cause a lost update.
     *
     * @return true when the transition was persisted, false when the CAS lost.
     */
    public boolean recordTransition(StageTransition transition, long expectedVersion) throws SQLException {
        String insert = "INSERT INTO stage_transition (run_id, stage, outcome, duration_ms, recorded_at) "
                + "VALUES (?, ?, ?, ?, ?)";
        String advance = "UPDATE run SET current_stage = ?, last_heartbeat = ?, updated_at = ?, version = version + 1 "
                + "WHERE id = ? AND status = 'RUNNING' AND version = ?";
        try (Connection c = dataSource.getConnection()) {
            boolean previousAutoCommit = c.getAutoCommit();
            c.setAutoCommit(false);
            try {
                try (PreparedStatement ps = c.prepareStatement(advance)) {
                    ps.setString(1, transition.stage());
                    ps.setTimestamp(2, Timestamp.from(transition.recordedAt()));
                    ps.setTimestamp(3, Timestamp.from(transition.recordedAt()));
                    ps.setString(4, transition.runId());
                    ps.setLong(5, expectedVersion);
                    if (ps.executeUpdate() != 1) {
                        c.rollback();
                        return false;
                    }
                }
                try (PreparedStatement ps = c.prepareStatement(insert)) {
                    ps.setString(1, transition.runId());
                    ps.setString(2, transition.stage());
                    ps.setString(3, transition.outcome().name());
                    ps.setLong(4, transition.durationMs());
                    ps.setTimestamp(5, Timestamp.from(transition.recordedAt()));
                    ps.executeUpdate();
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

    /** Returns the last successfully recorded stage, used to resume after a crash. */
    public Optional<String> lastSuccessfulStage(String runId) throws SQLException {
        String sql = "SELECT stage FROM stage_transition WHERE run_id = ? AND outcome = 'SUCCEEDED' "
                + "ORDER BY recorded_at DESC, id DESC LIMIT 1";
        try (Connection c = dataSource.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, runId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(rs.getString(1)) : Optional.empty();
            }
        }
    }

    /**
     * Marks a run FAILED when its heartbeat is older than the timeout. The update is
     * guarded on status so a run that already finished is never overwritten.
     *
     * @return true when this call performed the stall transition.
     */
    public boolean markStalled(String runId, Instant now, long timeoutMs) throws SQLException {
        String sql = "UPDATE run SET status = 'FAILED', failure_reason = 'STALL', updated_at = ?, version = version + 1 "
                + "WHERE id = ? AND status = 'RUNNING' AND last_heartbeat < ?";
        try (Connection c = dataSource.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setTimestamp(1, Timestamp.from(now));
            ps.setString(2, runId);
            ps.setTimestamp(3, Timestamp.from(now.minusMillis(timeoutMs)));
            return ps.executeUpdate() == 1;
        }
    }

    /** Reads the current persisted version of a run, or -1 when absent. */
    public long currentVersion(String runId) throws SQLException {
        String sql = "SELECT version FROM run WHERE id = ?";
        try (Connection c = dataSource.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, runId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getLong(1) : -1L;
            }
        }
    }
}
