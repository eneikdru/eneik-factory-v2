package com.eneik.factory.v2.persistence;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

/**
 * Integration coverage for the durable run store against a real SQL engine
 * (H2 in PostgreSQL compatibility mode).
 *
 * <p>Asserts the two properties the engine depends on: a replayed stage transition
 * is idempotent (no duplicated side effects) and resume reads the last successful
 * stage; and a missed heartbeat lets the run be marked STALLED, guarded on RUNNING.</p>
 */
class RunStoreIntegrationTest {

    private static final Instant T0 = Instant.parse("2026-01-01T00:00:00Z");

    private DriverManagerDataSource dataSource;
    private RunStore store;

    @BeforeEach
    void setUp() throws SQLException {
        dataSource = new DriverManagerDataSource(
                "jdbc:h2:mem:runstore-" + UUID.randomUUID() + ";MODE=PostgreSQL;DB_CLOSE_DELAY=-1",
                "sa",
                "");
        dataSource.setDriverClassName("org.h2.Driver");
        try (Connection c = dataSource.getConnection(); Statement st = c.createStatement()) {
            st.execute("CREATE TABLE run ("
                    + "id UUID PRIMARY KEY, "
                    + "status VARCHAR(16) NOT NULL, "
                    + "attempt INT NOT NULL DEFAULT 0, "
                    + "current_stage VARCHAR(64), "
                    + "last_success_stage VARCHAR(64), "
                    + "failure_reason VARCHAR(255), "
                    + "last_heartbeat_at TIMESTAMP, "
                    + "created_at TIMESTAMP NOT NULL, "
                    + "updated_at TIMESTAMP NOT NULL)");
            st.execute("CREATE TABLE stage_transition ("
                    + "run_id UUID NOT NULL, "
                    + "stage VARCHAR(64) NOT NULL, "
                    + "attempt INT NOT NULL, "
                    + "outcome VARCHAR(16) NOT NULL, "
                    + "duration_millis BIGINT NOT NULL, "
                    + "recorded_at TIMESTAMP NOT NULL, "
                    + "PRIMARY KEY (run_id, stage, attempt))");
        }
        store = new RunStore(dataSource);
    }

    private UUID newRunningRun() throws SQLException {
        UUID runId = UUID.randomUUID();
        store.createRun(runId, T0);
        assertEquals(RunStore.CasResult.APPLIED, store.transitionStatus(
                runId, RunStore.RunStatus.PENDING, RunStore.RunStatus.RUNNING, T0));
        return runId;
    }

    @Test
    void createRunIsIdempotent() throws SQLException {
        UUID runId = UUID.randomUUID();
        store.createRun(runId, T0);
        store.createRun(runId, T0);
        assertEquals(Optional.empty(), store.lastSuccessfulStage(runId));
    }

    @Test
    void successfulStageAdvancesLastSuccessfulStage() throws SQLException {
        UUID runId = newRunningRun();
        assertTrue(store.recordTransition(
                runId, "ingest", 1, RunStore.StageOutcome.SUCCEEDED, Duration.ofMillis(12), T0));
        assertEquals(Optional.of("ingest"), store.lastSuccessfulStage(runId));
    }

    @Test
    void replayedTransitionIsIdempotentAndDoesNotDuplicateSideEffects() throws SQLException {
        UUID runId = newRunningRun();
        assertTrue(store.recordTransition(
                runId, "ingest", 1, RunStore.StageOutcome.SUCCEEDED, Duration.ofMillis(12), T0));
        assertTrue(store.recordTransition(
                runId, "build", 1, RunStore.StageOutcome.SUCCEEDED, Duration.ofMillis(30), T0));
        assertEquals(Optional.of("build"), store.lastSuccessfulStage(runId));

        // Simulated crash-and-replay: the same (run, stage, attempt) is delivered again.
        assertFalse(store.recordTransition(
                runId, "ingest", 1, RunStore.StageOutcome.SUCCEEDED, Duration.ofMillis(12), T0),
                "a replayed transition must be reported as already recorded");
        assertEquals(Optional.of("build"), store.lastSuccessfulStage(runId),
                "replay must not roll the run back to an earlier stage");
    }

    @Test
    void resumeReadsLastSuccessfulStageAfterCrash() throws SQLException {
        UUID runId = newRunningRun();
        store.recordTransition(runId, "ingest", 1, RunStore.StageOutcome.SUCCEEDED, Duration.ofMillis(5), T0);
        store.recordTransition(runId, "build", 1, RunStore.StageOutcome.FAILED, Duration.ofMillis(7), T0);
        assertEquals(Optional.of("ingest"), store.lastSuccessfulStage(runId),
                "a failed attempt must not advance the resume point");
        store.recordTransition(runId, "build", 2, RunStore.StageOutcome.SUCCEEDED, Duration.ofMillis(9), T0);
        assertEquals(Optional.of("build"), store.lastSuccessfulStage(runId));
    }

    @Test
    void missedHeartbeatMarksRunStalled() throws SQLException {
        UUID runId = newRunningRun();
        store.heartbeat(runId, T0);
        assertEquals(RunStore.CasResult.APPLIED, store.markStalled(runId, T0.plusSeconds(120)));
        assertEquals(RunStore.CasResult.CONFLICT, store.markStalled(runId, T0.plusSeconds(180)),
                "a stalled run cannot be stalled twice");
    }

    @Test
    void statusTransitionIsCompareAndSwap() throws SQLException {
        UUID runId = newRunningRun();
        assertEquals(RunStore.CasResult.CONFLICT, store.transitionStatus(
                runId, RunStore.RunStatus.PENDING, RunStore.RunStatus.RUNNING, T0),
                "a stale expected status must not overwrite the current one");
        assertEquals(RunStore.CasResult.APPLIED, store.transitionStatus(
                runId, RunStore.RunStatus.RUNNING, RunStore.RunStatus.SUCCEEDED, T0));
        assertEquals(RunStore.CasResult.CONFLICT, store.transitionStatus(
                runId, RunStore.RunStatus.RUNNING, RunStore.RunStatus.FAILED, T0),
                "a terminal run must not be resurrected");
    }

    @Test
    void transitionStatusOnUnknownRunReportsNotFound() throws SQLException {
        assertEquals(RunStore.CasResult.NOT_FOUND, store.transitionStatus(
                UUID.randomUUID(), RunStore.RunStatus.PENDING, RunStore.RunStatus.RUNNING, T0));
    }
}
