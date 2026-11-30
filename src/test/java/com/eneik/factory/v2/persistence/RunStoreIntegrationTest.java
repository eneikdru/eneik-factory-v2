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
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Integration tests for {@link RunStore} against a real in-memory SQL engine.
 *
 * <p>These exercise the actual SQL: the idempotent ON CONFLICT insert, the
 * compare-and-swap status update, and the guarded stall marking. They are the
 * persistence half of the crash-resume and missed-heartbeat acceptance criteria.</p>
 */
class RunStoreIntegrationTest {

    private static final Instant T0 = Instant.parse("2026-01-01T00:00:00Z");

    private JdbcDataSource dataSource;
    private RunStore store;

    @BeforeEach
    void setUp() throws SQLException {
        dataSource = new JdbcDataSource();
        dataSource.setURL("jdbc:h2:mem:runstore-" + UUID.randomUUID()
                + ";MODE=PostgreSQL;DB_CLOSE_DELAY=-1");
        dataSource.setUser("sa");
        dataSource.setPassword("");
        try (Connection c = dataSource.getConnection(); Statement s = c.createStatement()) {
            s.execute("CREATE TABLE run ("
                    + "id UUID PRIMARY KEY, "
                    + "status VARCHAR(16) NOT NULL, "
                    + "attempt INT NOT NULL, "
                    + "last_success_stage VARCHAR(128), "
                    + "current_stage VARCHAR(128), "
                    + "failure_reason VARCHAR(128), "
                    + "last_heartbeat_at TIMESTAMP, "
                    + "created_at TIMESTAMP NOT NULL, "
                    + "updated_at TIMESTAMP NOT NULL)");
            s.execute("CREATE TABLE stage_transition ("
                    + "run_id UUID NOT NULL, "
                    + "stage VARCHAR(128) NOT NULL, "
                    + "attempt INT NOT NULL, "
                    + "outcome VARCHAR(16) NOT NULL, "
                    + "duration_millis BIGINT NOT NULL, "
                    + "recorded_at TIMESTAMP NOT NULL, "
                    + "PRIMARY KEY (run_id, stage, attempt))");
        }
        store = new RunStore(dataSource);
    }

    @Test
    void createRunIsIdempotent() throws SQLException {
        UUID runId = UUID.randomUUID();
        store.createRun(runId, T0);
        store.createRun(runId, T0);
        assertEquals(Optional.empty(), store.lastSuccessfulStage(runId));
    }

    @Test
    void successfulStageAdvancesLastSuccessStage() throws SQLException {
        UUID runId = UUID.randomUUID();
        store.createRun(runId, T0);
        assertEquals(RunStore.CasResult.APPLIED,
                store.transitionStatus(runId, RunStore.RunStatus.PENDING, RunStore.RunStatus.RUNNING, T0));

        assertTrue(store.recordTransition(runId, "fetch", 1, RunStore.StageOutcome.SUCCEEDED,
                Duration.ofMillis(5), T0.plusSeconds(1)));
        assertEquals(Optional.of("fetch"), store.lastSuccessfulStage(runId));
    }

    @Test
    void replayingIdenticalTransitionIsNotDuplicated() throws SQLException {
        UUID runId = UUID.randomUUID();
        store.createRun(runId, T0);
        store.transitionStatus(runId, RunStore.RunStatus.PENDING, RunStore.RunStatus.RUNNING, T0);

        assertTrue(store.recordTransition(runId, "fetch", 1, RunStore.StageOutcome.SUCCEEDED,
                Duration.ofMillis(5), T0.plusSeconds(1)));
        // Simulated crash + replay of the same stage/attempt must be a no-op.
        assertFalse(store.recordTransition(runId, "fetch", 1, RunStore.StageOutcome.SUCCEEDED,
                Duration.ofMillis(5), T0.plusSeconds(2)));
        assertEquals(Optional.of("fetch"), store.lastSuccessfulStage(runId));
    }

    @Test
    void resumeFromLastSuccessfulStageAfterCrash() throws SQLException {
        UUID runId = UUID.randomUUID();
        store.createRun(runId, T0);
        store.transitionStatus(runId, RunStore.RunStatus.PENDING, RunStore.RunStatus.RUNNING, T0);
        store.recordTransition(runId, "fetch", 1, RunStore.StageOutcome.SUCCEEDED,
                Duration.ofMillis(5), T0.plusSeconds(1));
        store.recordTransition(runId, "transform", 1, RunStore.StageOutcome.SUCCEEDED,
                Duration.ofMillis(5), T0.plusSeconds(2));

        // Crash before the next stage: the last successful stage is the resume point.
        assertEquals(Optional.of("transform"), store.lastSuccessfulStage(runId));
    }

    @Test
    void missedHeartbeatMarksRunStalled() throws SQLException {
        UUID runId = UUID.randomUUID();
        store.createRun(runId, T0);
        store.transitionStatus(runId, RunStore.RunStatus.PENDING, RunStore.RunStatus.RUNNING, T0);

        assertEquals(RunStore.CasResult.APPLIED, store.markStalled(runId, T0.plusSeconds(60)));
        // A second stall attempt on an already-stalled run is a conflict, not a silent overwrite.
        assertEquals(RunStore.CasResult.CONFLICT, store.markStalled(runId, T0.plusSeconds(120)));
    }

    @Test
    void statusTransitionIsCompareAndSwap() throws SQLException {
        UUID runId = UUID.randomUUID();
        store.createRun(runId, T0);
        assertEquals(RunStore.CasResult.APPLIED,
                store.transitionStatus(runId, RunStore.RunStatus.PENDING, RunStore.RunStatus.RUNNING, T0));
        // Second attempt with the stale expected state must conflict.
        assertEquals(RunStore.CasResult.CONFLICT,
                store.transitionStatus(runId, RunStore.RunStatus.PENDING, RunStore.RunStatus.RUNNING, T0));
        assertEquals(RunStore.CasResult.NOT_FOUND,
                store.transitionStatus(UUID.randomUUID(), RunStore.RunStatus.PENDING,
                        RunStore.RunStatus.RUNNING, T0));
    }
}
