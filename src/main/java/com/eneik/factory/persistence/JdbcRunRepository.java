package com.eneik.factory.persistence;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import javax.sql.DataSource;

/** JDBC implementation of {@link RunRepository}. */
public final class JdbcRunRepository implements RunRepository {

    static final String STALL_REASON = "STALLED: no heartbeat within timeout";

    private final DataSource dataSource;

    public JdbcRunRepository(DataSource dataSource) {
        this.dataSource = Objects.requireNonNull(dataSource, "dataSource");
    }

    @Override
    public void createRun(String runId, Instant now) {
        String sql = "INSERT INTO run (id, status, current_stage, last_heartbeat, version, created_at, updated_at) "
                + "VALUES (?, ?, NULL, ?, 0, ?, ?) ON CONFLICT (id) DO NOTHING";
        try (Connection c = dataSource.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, runId);
            ps.setString(2, RunStatus.RUNNING.name());
            ps.setTimestamp(3, Timestamp.from(now));
            ps.setTimestamp(4, Timestamp.from(now));
            ps.setTimestamp(5, Timestamp.from(now));
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new PersistenceException("createRun failed for " + runId, e);
        }
    }

    @Override
    public boolean recordTransition(StageTransition transition) {
        String insert = "INSERT INTO stage_transition "
                + "(run_id, stage, outcome, duration_millis, sequence_no, recorded_at) "
                + "VALUES (?, ?, ?, ?, ?, ?) ON CONFLICT (run_id, stage) DO NOTHING";
        String advance = "UPDATE run SET current_stage = ?, last_heartbeat = ?, updated_at = ?, "
                + "version = version + 1 WHERE id = ? AND status = ?";
        try (Connection c = dataSource.getConnection()) {
            boolean previousAutoCommit = c.getAutoCommit();
            c.setAutoCommit(false);
            try {
                int inserted;
                try (PreparedStatement ps = c.prepareStatement(insert)) {
                    ps.setString(1, transition.runId());
                    ps.setString(2, transition.stage());
                    ps.setString(3, transition.outcome().name());
                    ps.setLong(4, transition.durationMillis());
                    ps.setLong(5, transition.sequenceNo());
                    ps.setTimestamp(6, Timestamp.from(transition.recordedAt()));
                    inserted = ps.executeUpdate();
                }
                if (inserted == 0) {
                    c.rollback();
                    return false;
                }
                try (PreparedStatement ps = c.prepareStatement(advance)) {
                    ps.setString(1, transition.stage());
                    ps.setTimestamp(2, Timestamp.from(transition.recordedAt()));
                    ps.setTimestamp(3, Timestamp.from(transition.recordedAt()));
                    ps.setString(4, transition.runId());
                    ps.setString(5, RunStatus.RUNNING.name());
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
        } catch (SQLException e) {
            throw new PersistenceException("recordTransition failed for " + transition.runId(), e);
        }
    }

    @Override
    public Optional<StageTransition> lastSuccessfulStage(String runId) {
        String sql = "SELECT run_id, stage, outcome, duration_millis, sequence_no, recorded_at "
                + "FROM stage_transition WHERE run_id = ? AND outcome = ? "
                + "ORDER BY sequence_no DESC LIMIT 1";
        try (Connection c = dataSource.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, runId);
            ps.setString(2, StageOutcome.SUCCEEDED.name());
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(map(rs)) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new PersistenceException("lastSuccessfulStage failed for " + runId, e);
        }
    }

    @Override
    public List<StageTransition> history(String runId) {
        String sql = "SELECT run_id, stage, outcome, duration_millis, sequence_no, recorded_at "
                + "FROM stage_transition WHERE run_id = ? ORDER BY sequence_no ASC";
        try (Connection c = dataSource.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, runId);
            List<StageTransition> out = new ArrayList<>();
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    out.add(map(rs));
                }
            }
            return out;
        } catch (SQLException e) {
            throw new PersistenceException("history failed for " + runId, e);
        }
    }

    @Override
    public boolean heartbeat(String runId, Instant now) {
        String sql = "UPDATE run SET last_heartbeat = ?, updated_at = ?, version = version + 1 "
                + "WHERE id = ? AND status = ?";
        try (Connection c = dataSource.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setTimestamp(1, Timestamp.from(now));
            ps.setTimestamp(2, Timestamp.from(now));
            ps.setString(3, runId);
            ps.setString(4, RunStatus.RUNNING.name());
            return ps.executeUpdate() == 1;
        } catch (SQLException e) {
            throw new PersistenceException("heartbeat failed for " + runId, e);
        }
    }

    @Override
    public boolean markFailed(String runId, RunStatus expected, String reason, Instant now) {
        String sql = "UPDATE run SET status = ?, failure_reason = ?, updated_at = ?, "
                + "version = version + 1 WHERE id = ? AND status = ?";
        try (Connection c = dataSource.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, RunStatus.FAILED.name());
            ps.setString(2, reason);
            ps.setTimestamp(3, Timestamp.from(now));
            ps.setString(4, runId);
            ps.setString(5, expected.name());
            return ps.executeUpdate() == 1;
        } catch (SQLException e) {
            throw new PersistenceException("markFailed failed for " + runId, e);
        }
    }

    @Override
    public List<String> markStalledRuns(Duration timeout, Instant now) {
        Instant cutoff = now.minus(timeout);
        String select = "SELECT id FROM run WHERE status = ? AND "
                + "(last_heartbeat IS NULL OR last_heartbeat < ?)";
        String update = "UPDATE run SET status = ?, failure_reason = ?, updated_at = ?, "
                + "version = version + 1 WHERE id = ? AND status = ?";
        List<String> marked = new ArrayList<>();
        try (Connection c = dataSource.getConnection()) {
            boolean previousAutoCommit = c.getAutoCommit();
            c.setAutoCommit(false);
            try {
                List<String> candidates = new ArrayList<>();
                try (PreparedStatement ps = c.prepareStatement(select)) {
                    ps.setString(1, RunStatus.RUNNING.name());
                    ps.setTimestamp(2, Timestamp.from(cutoff));
                    try (ResultSet rs = ps.executeQuery()) {
                        while (rs.next()) {
                            candidates.add(rs.getString(1));
                        }
                    }
                }
                try (PreparedStatement ps = c.prepareStatement(update)) {
                    for (String id : candidates) {
                        ps.setString(1, RunStatus.FAILED.name());
                        ps.setString(2, STALL_REASON);
                        ps.setTimestamp(3, Timestamp.from(now));
                        ps.setString(4, id);
                        ps.setString(5, RunStatus.RUNNING.name());
                        if (ps.executeUpdate() == 1) {
                            marked.add(id);
                        }
                    }
                }
                c.commit();
                return marked;
            } catch (SQLException e) {
                c.rollback();
                throw e;
            } finally {
                c.setAutoCommit(previousAutoCommit);
            }
        } catch (SQLException e) {
            throw new PersistenceException("markStalledRuns failed", e);
        }
    }

    @Override
    public Optional<RunStatus> status(String runId) {
        String sql = "SELECT status FROM run WHERE id = ?";
        try (Connection c = dataSource.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, runId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(RunStatus.valueOf(rs.getString(1))) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new PersistenceException("status failed for " + runId, e);
        }
    }

    private static StageTransition map(ResultSet rs) throws SQLException {
        return new StageTransition(
                rs.getString("run_id"),
                rs.getString("stage"),
                StageOutcome.valueOf(rs.getString("outcome")),
                rs.getLong("duration_millis"),
                rs.getLong("sequence_no"),
                rs.getTimestamp("recorded_at").toInstant());
    }
}
