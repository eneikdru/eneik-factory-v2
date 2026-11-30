package com.eneik.factory.v2.persistence;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.Connection;
import java.sql.Statement;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Integration verification of {@link RunStore} against a real SQL engine (H2).
 *
 * <p>Asserts the crash-resume contract: after a simulated crash the run resumes from
 * the last successful stage, replaying a transition is idempotent (no duplicated side
 * effects), and a missed heartbeat marks the run stalled/failed. All timestamps are
 * fixed so the outcome is reproducible.</p>
 */
class RunStoreIntegrationTest {

    private static final Instant T0 = Instant.parse("2026-01-01T00:00:00Z");
    private static final Instant T1 = T0.plusSeconds(10);
    private static final Instant T2 = T0.plusSeconds(20);

    private JdbcDataSource dataSource;
    private RunStore store;

    @BeforeEach
    void setUp() throws Exception {
        dataSource = new JdbcDataSource();
        dataSource.setURL("jdbc:h2:mem:runstore-" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1");
        dataSource.setUser("sa");
        dataSource.setPassword("");
        try (Connection c = dataSource.getConnection(); Statement s = c.createStatement()) {
            s.execute("CREATE TABLE run ("
                    + "id UUID PRIMARY KEY, "
                    + "status VARCHAR(32) NOT NULL, "
                    + "attempt INT NOT NULL, "
                    + "last_success_stage VARCHAR(128), "
                    + "current_stage VARCHAR(128), "
                    + "failure_reason VARCHAR(255), "
                    + "last_heartbeat_at TIMESTAMP, "
                    + "created_at TIMESTAMP NOT NULL, "
                    + "updated_at TIMESTAMP NOT NULL)");
            s.execute("CREATE TABLE stage_transition ("
                    + "run_id UUID NOT NULL, "
                    + "stage VARCHAR(128) NOT NULL, "
                    + "attempt INT NOT NULL, "
                    + "outcome VARCHAR(32) NOT NULL, "
                    + "duration_millis BIGINT NOT NULL, "
                    + "recorded_at TIMESTAMP NOT NULL, "
                    + "PRIMARY KEY (run_id, stage, attempt))");
        }
        store = new RunStore(dataSource);
    }

    @Test
    void createRunIsIdempotent() throws Exception {
        UUID runId = UUID.randomUUID();
        store.createRun(runId, T0);
        store.createRun(runId, T1);
        assertEquals(RunStore.CasResult.APPLIED,
                store.transitionStatus(runId, RunStore.RunStatus.PENDING, RunStore.RunStatus.RUNNING, T1));
    }

    @Test
    void crashResumesFromLastSuccessfulStage() throws Exception {
        UUID runId = UUID.randomUUID();
        store.createRun(runId, T0);
        store.transitionStatus(runId, RunStore.RunStatus.PENDING, RunStore.RunStatus.RUNNING, T0);

        assertTrue(store.recordTransition(runId, "ingest", 1, RunStore.StageOutcome.SUCCEEDED, Duration.ofMillis(5), T0));
        assertTrue(store.recordTransition(runId, "transform", 1, RunStore.StageOutcome.SUCCEEDED, Duration.ofMillis(7), T1));

        // Simulated crash: a fresh store instance reads durable state.
        RunStore recovered = new RunStore(dataSource);
        Optional<String> last = recovered.lastSuccessfulStage(runId);
        assertTrue(last.isPresent());
        assertEquals("transform", last.get());
    }

    @Test
    void replayingTransitionHasNoDuplicatedSideEffects() throws Exception {
        UUID runId = UUID.randomUUID();
        store.createRun(runId, T0);
        store.transitionStatus(runId, RunStore.RunStatus.PENDING, RunStore.RunStatus.RUNNING, T0);

        assertTrue(store.recordTransition(runId, "ingest", 1, RunStore.StageOutcome.SUCCEEDED, Duration.ofMillis(5), T0));
        // Replay of the identical (run, stage, attempt) must be a no-op.
        assertFalse(store.recordTransition(runId, "ingest", 1, RunStore.StageOutcome.SUCCEEDED, Duration.ofMillis(5), T0));

        assertEquals("ingest", store.lastSuccessfulStage(runId).orElseThrow());
    }

    @Test
    void failedStageDoesNotAdvanceLastSuccessfulStage() throws Exception {
        UUID runId = UUID.randomUUID();
        store.createRun(runId, T0);
        store.transitionStatus(runId, RunStore.RunStatus.PENDING, RunStore.RunStatus.RUNNING, T0);

        assertTrue(store.recordTransition(runId, "ingest", 1, RunStore.StageOutcome.SUCCEEDED, Duration.ofMillis(5), T0));
        assertTrue(store.recordTransition(runId, "transform", 1, RunStore.StageOutcome.FAILED, Duration.ofMillis(9), T1));

        assertEquals("ingest", store.lastSuccessfulStage(runId).orElseThrow());
    }

    @Test
    void missedHeartbeatMarksRunStalled() throws Exception {
        UUID runId = UUID.randomUUID();
        store.createRun(runId, T0);
        store.transitionStatus(runId, RunStore.RunStatus.PENDING, RunStore.RunStatus.RUNNING, T0);

        // No heartbeat recorded; stall detector fires.
        assertEquals(RunStore.CasResult.APPLIED, store.markStalled(runId, T2));
        // A second stall attempt on an already-stalled run is a conflict, not a silent overwrite.
        assertEquals(RunStore.CasResult.CONFLICT, store.markStalled(runId, T2));
    }

    @Test
    void heartbeatOnlyAppliesToRunningRun() throws Exception {
        UUID runId = UUID.randomUUID();
        store.createRun(runId, T0);
        // PENDING run: heartbeat is a no-op, run stays PENDING and can still start.
        store.heartbeat(runId, T1);
        assertEquals(RunStore.CasResult.APPLIED,
                store.transitionStatus(runId, RunStore.RunStatus.PENDING, RunStore.RunStatus.RUNNING, T1));
    }

    @Test
    void transitionStatusIsCompareAndSwap() throws Exception {
        UUID runId = UUID.randomUUID();
        store.createRun(runId, T0);
        assertEquals(RunStore.CasResult.APPLIED,
                store.transitionStatus(runId, RunStore.RunStatus.PENDING, RunStore.RunStatus.RUNNING, T0));
        // Stale expected state must not resurrect a finished run.
        assertEquals(RunStore.CasResult.CONFLICT,
                store.transitionStatus(runId, RunStore.RunStatus.PENDING, RunStore.RunStatus.RUNNING, T1));
    }

    @Test
    void transitionStatusOnMissingRunIsNotFound() throws Exception {
        assertEquals(RunStore.CasResult.NOT_FOUND,
                store.transitionStatus(UUID.randomUUID(), RunStore.RunStatus.PENDING, RunStore.RunStatus.RUNNING, T0));
    }
}
