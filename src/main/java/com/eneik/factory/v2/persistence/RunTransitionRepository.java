package com.eneik.factory.v2.persistence;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Durable store for run state and stage-transition history.
 *
 * <p>All writes are single-statement and atomic. Status transitions use
 * compare-and-swap semantics ({@code UPDATE ... WHERE status = ?}) so a
 * concurrent writer can never resurrect or duplicate finished work.
 */
public final class RunTransitionRepository {

    private static final String INSERT_TRANSITION =
            "INSERT INTO stage_transition "
                    + "(run_id, stage, outcome, duration_millis, sequence_no) "
                    + "VALUES (?, ?, ?, ?, ?)";

    private static final String SELECT_LAST_SUCCESSFUL_STAGE =
            "SELECT stage FROM stage_transition "
                    + "WHERE run_id = ? AND outcome = 'SUCCEEDED' "
                    + "ORDER BY sequence_no DESC LIMIT 1";

    private static final String CAS_UPDATE_STATUS =
            "UPDATE orchestration_run SET status = ?, failure_reason = ?, "
                    + "updated_at = CURRENT_TIMESTAMP, version = version + 1 "
                    + "WHERE run_id = ? AND status = ?";

    private static final String MARK_STALLED =
            "UPDATE orchestration_run SET status = 'STALLED', failure_reason = ?, "
                    + "updated_at = CURRENT_TIMESTAMP, version = version + 1 "
                    + "WHERE run_id = ? AND status = 'RUNNING' "
                    + "AND last_heartbeat_at < ?";

    private static final String TOUCH_HEARTBEAT =
            "UPDATE orchestration_run SET last_heartbeat_at = ?, updated_at = CURRENT_TIMESTAMP "
                    + "WHERE run_id = ? AND status = 'RUNNING'";

    private final Connection connection;

    public RunTransitionRepository(Connection connection) {
        this.connection = Objects.requireNonNull(connection, "connection");
    }

    /**
     * Records a completed stage transition in a single atomic write.
     *
     * @return the assigned sequence number
     */
    public int recordTransition(
            String runId, String stage, String outcome, Duration duration) throws SQLException {
        Objects.requireNonNull(runId, "runId");
        Objects.requireNonNull(stage, "stage");
        Objects.requireNonNull(outcome, "outcome");
        Objects.requireNonNull(duration, "duration");

        int sequence = nextSequence(runId);
        try (PreparedStatement ps = connection.prepareStatement(INSERT_TRANSITION)) {
            ps.setString(1, runId);
            ps.setString(2, stage);
            ps.setString(3, outcome);
            ps.setLong(4, duration.toMillis());
            ps.setInt(5, sequence);
            ps.executeUpdate();
        }
        return sequence;
    }

    /** Returns the last stage that completed successfully, for crash resume. */
    public Optional<String> lastSuccessfulStage(String runId) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(SELECT_LAST_SUCCESSFUL_STAGE)) {
            ps.setString(1, runId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(rs.getString(1)) : Optional.empty();
            }
        }
    }

    /**
     * Compare-and-swap status transition. Returns {@code true} only if the row
     * was still in {@code expectedStatus} at write time.
     */
    public boolean compareAndSetStatus(
            String runId, String expectedStatus, String newStatus, String failureReason)
            throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(CAS_UPDATE_STATUS)) {
            ps.setString(1, newStatus);
            ps.setString(2, failureReason);
            ps.setString(3, runId);
            ps.setString(4, expectedStatus);
            return ps.executeUpdate() == 1;
        }
    }

    /**
     * Marks a run as stalled if its heartbeat is older than the timeout.
     * Guarded by status and heartbeat in the same statement.
     */
    public boolean markStalled(String runId, Instant now, Duration timeout) throws SQLException {
        Instant cutoff = now.minus(timeout);
        try (PreparedStatement ps = connection.prepareStatement(MARK_STALLED)) {
            ps.setString(1, "no heartbeat since " + cutoff);
            ps.setString(2, runId);
            ps.setObject(3, OffsetDateTime.ofInstant(cutoff, ZoneOffset.UTC));
            return ps.executeUpdate() == 1;
        }
    }

    public boolean touchHeartbeat(String runId, Instant at) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(TOUCH_HEARTBEAT)) {
            ps.setObject(1, OffsetDateTime.ofInstant(at, ZoneOffset.UTC));
            ps.setString(2, runId);
            return ps.executeUpdate() == 1;
        }
    }

    private int nextSequence(String runId) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT COALESCE(MAX(sequence_no), 0) + 1 FROM stage_transition WHERE run_id = ?")) {
            ps.setString(1, runId);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getInt(1);
            }
        }
    }
}
