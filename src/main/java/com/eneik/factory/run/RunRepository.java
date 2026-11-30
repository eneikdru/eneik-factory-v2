package com.eneik.factory.run;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * Persistence for runs and their stage-transition history.
 *
 * <p>All state-changing operations are single atomic statements guarded by a
 * predicate on the current status, so a concurrent writer can never resurrect
 * or duplicate finished work (compare-and-swap semantics).</p>
 */
public final class RunRepository {

    private static final String INSERT_TRANSITION = """
            INSERT INTO stage_transition (id, run_id, stage, outcome, duration_ms, recorded_at)
            VALUES (?, ?, ?, ?, ?, ?)
            """;

    private static final String UPDATE_RUN_STAGE = """
            UPDATE run
               SET current_stage = ?, last_heartbeat = ?, updated_at = ?, version = version + 1
             WHERE id = ? AND status = 'RUNNING' AND version = ?
            """;

    private static final String MARK_FAILED = """
            UPDATE run
               SET status = 'FAILED', failure_reason = ?, updated_at = ?, version = version + 1
             WHERE id = ? AND status = 'RUNNING'
            """;

    private static final String SELECT_RUN = """
            SELECT id, status, current_stage, last_heartbeat, failure_reason,
                   created_at, updated_at, version
              FROM run
             WHERE id = ?
            """;

    private static final String SELECT_TRANSITIONS = """
            SELECT id, run_id, stage, outcome, duration_ms, recorded_at
              FROM stage_transition
             WHERE run_id = ?
             ORDER BY recorded_at ASC, id ASC
            """;

    private final Supplier<Connection> connections;
    private final Supplier<Long> idGenerator;
    private final Clock clock;

    public RunRepository(Supplier<Connection> connections, Supplier<Long> idGenerator, Clock clock) {
        this.connections = Objects.requireNonNull(connections, "connections");
        this.idGenerator = Objects.requireNonNull(idGenerator, "idGenerator");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /**
     * Records a completed stage and advances the run's current stage in one
     * transaction. Returns {@code false} when the run is no longer RUNNING or
     * the supplied version is stale, in which case nothing is written.
     */
    public boolean recordStageCompletion(
            String runId, String stage, StageOutcome outcome, long durationMs, long expectedVersion)
            throws SQLException {
        Objects.requireNonNull(runId, "runId");
        Objects.requireNonNull(stage, "stage");
        Objects.requireNonNull(outcome, "outcome");
        Instant now = clock.instant();

        try (Connection connection = connections.get()) {
            connection.setAutoCommit(false);
            try {
                int updated;
                try (PreparedStatement statement = connection.prepareStatement(UPDATE_RUN_STAGE)) {
                    statement.setString(1, stage);
                    statement.setObject(2, now);
                    statement.setObject(3, now);
                    statement.setString(4, runId);
                    statement.setLong(5, expectedVersion);
                    updated = statement.executeUpdate();
                }
                if (updated == 0) {
                    connection.rollback();
                    return false;
                }
                try (PreparedStatement statement = connection.prepareStatement(INSERT_TRANSITION)) {
                    statement.setLong(1, idGenerator.get());
                    statement.setString(2, runId);
                    statement.setString(3, stage);
                    statement.setString(4, outcome.name());
                    statement.setLong(5, durationMs);
                    statement.setObject(6, now);
                    statement.executeUpdate();
                }
                connection.commit();
                return true;
            } catch (SQLException failure) {
                connection.rollback();
                throw failure;
            } finally {
                connection.setAutoCommit(true);
            }
        }
    }

    /**
     * Marks a RUNNING run as FAILED with a stall reason. Idempotent: a second
     * call on an already-terminal run is a no-op returning {@code false}.
     */
    public boolean markStalled(String runId, String reason) throws SQLException {
        Objects.requireNonNull(runId, "runId");
        Objects.requireNonNull(reason, "reason");
        try (Connection connection = connections.get();
             PreparedStatement statement = connection.prepareStatement(MARK_FAILED)) {
            statement.setString(1, reason);
            statement.setObject(2, clock.instant());
            statement.setString(3, runId);
            return statement.executeUpdate() == 1;
        }
    }

    /**
     * Detects runs whose last heartbeat is older than {@code timeout} and marks
     * them FAILED with a stall reason. Returns the ids that were transitioned.
     */
    public List<String> detectStalls(Duration timeout) throws SQLException {
        Objects.requireNonNull(timeout, "timeout");
        Instant cutoff = clock.instant().minus(timeout);
        List<String> stalled = new ArrayList<>();
        try (Connection connection = connections.get();
             PreparedStatement statement = connection.prepareStatement(
                     "SELECT id FROM run WHERE status = 'RUNNING' AND last_heartbeat < ?")) {
            statement.setObject(1, cutoff);
            try (ResultSet rows = statement.executeQuery()) {
                while (rows.next()) {
                    stalled.add(rows.getString(1));
                }
            }
        }
        List<String> transitioned = new ArrayList<>();
        for (String runId : stalled) {
            if (markStalled(runId, "stalled: no heartbeat within " + timeout)) {
                transitioned.add(runId);
            }
        }
        return transitioned;
    }

    public Optional<RunRecord> findRun(String runId) throws SQLException {
        try (Connection connection = connections.get();
             PreparedStatement statement = connection.prepareStatement(SELECT_RUN)) {
            statement.setString(1, runId);
            try (ResultSet rows = statement.executeQuery()) {
                if (!rows.next()) {
                    return Optional.empty();
                }
                return Optional.of(new RunRecord(
                        rows.getString("id"),
                        RunStatus.valueOf(rows.getString("status")),
                        rows.getString("current_stage"),
                        rows.getObject("last_heartbeat", java.time.OffsetDateTime.class) == null
                                ? null
                                : rows.getObject("last_heartbeat", java.time.OffsetDateTime.class).toInstant(),
                        rows.getString("failure_reason"),
                        rows.getObject("created_at", java.time.OffsetDateTime.class).toInstant(),
                        rows.getObject("updated_at", java.time.OffsetDateTime.class).toInstant(),
                        rows.getLong("version")));
            }
        }
    }

    public List<StageTransition> findTransitions(String runId) throws SQLException {
        List<StageTransition> result = new ArrayList<>();
        try (Connection connection = connections.get();
             PreparedStatement statement = connection.prepareStatement(SELECT_TRANSITIONS)) {
            statement.setString(1, runId);
            try (ResultSet rows = statement.executeQuery()) {
                while (rows.next()) {
                    result.add(new StageTransition(
                            rows.getLong("id"),
                            rows.getString("run_id"),
                            rows.getString("stage"),
                            StageOutcome.valueOf(rows.getString("outcome")),
                            rows.getLong("duration_ms"),
                            rows.getObject("recorded_at", java.time.OffsetDateTime.class).toInstant()));
                }
            }
        }
        return result;
    }
}
