package com.eneik.factory.run;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class RunRepositoryTest {

    private static final Instant FIXED_NOW = Instant.parse("2026-11-29T22:34:31Z");

    private Connection connection;
    private RunRepository repository;
    private final AtomicLong ids = new AtomicLong(1000L);

    @BeforeEach
    void setUp() throws Exception {
        connection = DriverManager.getConnection("jdbc:h2:mem:run;DB_CLOSE_DELAY=-1", "sa", "");
        try (Statement statement = connection.createStatement()) {
            statement.execute("DROP ALL OBJECTS");
            statement.execute("""
                    CREATE TABLE run (
                        id VARCHAR(64) PRIMARY KEY,
                        status VARCHAR(16) NOT NULL,
                        current_stage VARCHAR(64),
                        last_heartbeat TIMESTAMP WITH TIME ZONE,
                        failure_reason VARCHAR(512),
                        created_at TIMESTAMP WITH TIME ZONE NOT NULL,
                        updated_at TIMESTAMP WITH TIME ZONE NOT NULL,
                        version BIGINT NOT NULL DEFAULT 0)
                    """);
            statement.execute("""
                    CREATE TABLE stage_transition (
                        id BIGINT PRIMARY KEY,
                        run_id VARCHAR(64) NOT NULL REFERENCES run (id),
                        stage VARCHAR(64) NOT NULL,
                        outcome VARCHAR(16) NOT NULL,
                        duration_ms BIGINT NOT NULL,
                        recorded_at TIMESTAMP WITH TIME ZONE NOT NULL,
                        UNIQUE (run_id, stage))
                    """);
            statement.execute("INSERT INTO run (id, status, current_stage, last_heartbeat, created_at, updated_at, version) "
                    + "VALUES ('r1', 'RUNNING', 'stage-1', TIMESTAMP WITH TIME ZONE '2026-11-29 22:34:31+00', "
                    + "TIMESTAMP WITH TIME ZONE '2026-11-29 22:00:00+00', TIMESTAMP WITH TIME ZONE '2026-11-29 22:00:00+00', 0)");
        }
        Clock clock = Clock.fixed(FIXED_NOW, ZoneOffset.UTC);
        repository = new RunRepository(() -> connection, ids::incrementAndGet, clock);
    }

    @Test
    void recordsTransitionAndAdvancesStageAtomically() throws Exception {
        assertTrue(repository.recordStageCompletion("r1", "stage-2", StageOutcome.SUCCEEDED, 1200L, 0L));

        RunRecord run = repository.findRun("r1").orElseThrow();
        assertEquals("stage-2", run.currentStage());
        assertEquals(1L, run.version());

        List<StageTransition> transitions = repository.findTransitions("r1");
        assertEquals(1, transitions.size());
        assertEquals("stage-2", transitions.get(0).stage());
        assertEquals(StageOutcome.SUCCEEDED, transitions.get(0).outcome());
        assertEquals(1200L, transitions.get(0).durationMs());
    }

    @Test
    void staleVersionIsRejectedWithoutLostUpdate() throws Exception {
        assertTrue(repository.recordStageCompletion("r1", "stage-2", StageOutcome.SUCCEEDED, 10L, 0L));
        assertFalse(repository.recordStageCompletion("r1", "stage-3", StageOutcome.SUCCEEDED, 10L, 0L));

        RunRecord run = repository.findRun("r1").orElseThrow();
        assertEquals("stage-2", run.currentStage());
        assertEquals(1L, run.version());
        assertEquals(1, repository.findTransitions("r1").size());
    }

    @Test
    void completedStageIsNotRepeated() throws Exception {
        assertTrue(repository.recordStageCompletion("r1", "stage-2", StageOutcome.SUCCEEDED, 10L, 0L));
        boolean repeated = repository.recordStageCompletion("r1", "stage-2", StageOutcome.SUCCEEDED, 10L, 1L);
        assertFalse(repeated);
        assertEquals(1, repository.findTransitions("r1").size());
    }

    @Test
    void stallDetectorMarksRunFailedWithReason() throws Exception {
        List<String> stalled = repository.detectStalls(Duration.ofMinutes(5));
        assertEquals(List.of("r1"), stalled);

        RunRecord run = repository.findRun("r1").orElseThrow();
        assertEquals(RunStatus.FAILED, run.status());
        assertTrue(run.failureReason().startsWith("stalled:"));

        assertTrue(repository.detectStalls(Duration.ofMinutes(5)).isEmpty());
    }
}
