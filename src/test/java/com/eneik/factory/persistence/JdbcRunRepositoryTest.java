package com.eneik.factory.persistence;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.Connection;
import java.sql.Statement;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

class JdbcRunRepositoryTest {

    private static final Instant T0 = Instant.parse("2026-11-29T22:34:31Z");

    private DriverManagerDataSource dataSource;
    private JdbcRunRepository repository;

    @BeforeEach
    void setUp() throws Exception {
        dataSource = new DriverManagerDataSource(
                "jdbc:h2:mem:runrepo;DB_CLOSE_DELAY=-1;MODE=PostgreSQL", "sa", "");
        try (Connection c = dataSource.getConnection(); Statement s = c.createStatement()) {
            s.execute("DROP ALL OBJECTS");
            s.execute("CREATE TABLE run (id VARCHAR(64) PRIMARY KEY, status VARCHAR(32) NOT NULL, "
                    + "current_stage VARCHAR(128), last_heartbeat TIMESTAMP WITH TIME ZONE, "
                    + "failure_reason VARCHAR(512), version BIGINT NOT NULL DEFAULT 0, "
                    + "created_at TIMESTAMP WITH TIME ZONE NOT NULL, updated_at TIMESTAMP WITH TIME ZONE NOT NULL)");
            s.execute("CREATE TABLE stage_transition (run_id VARCHAR(64) NOT NULL, stage VARCHAR(128) NOT NULL, "
                    + "outcome VARCHAR(32) NOT NULL, duration_millis BIGINT NOT NULL, sequence_no BIGINT NOT NULL, "
                    + "recorded_at TIMESTAMP WITH TIME ZONE NOT NULL, PRIMARY KEY (run_id, stage))");
        }
        repository = new JdbcRunRepository(dataSource);
    }

    @Test
    void transitionIsStoredWithRunIdStageOutcomeAndDuration() {
        repository.createRun("run-1", T0);
        boolean stored = repository.recordTransition(
                new StageTransition("run-1", "build", StageOutcome.SUCCEEDED, 1200L, 1L, T0.plusSeconds(1)));

        assertTrue(stored);
        List<StageTransition> history = repository.history("run-1");
        assertEquals(1, history.size());
        assertEquals("run-1", history.get(0).runId());
        assertEquals("build", history.get(0).stage());
        assertEquals(StageOutcome.SUCCEEDED, history.get(0).outcome());
        assertEquals(1200L, history.get(0).durationMillis());
    }

    @Test
    void duplicateTransitionIsRejectedByCompareAndSwap() {
        repository.createRun("run-1", T0);
        StageTransition first =
                new StageTransition("run-1", "build", StageOutcome.SUCCEEDED, 10L, 1L, T0.plusSeconds(1));
        StageTransition second =
                new StageTransition("run-1", "build", StageOutcome.SUCCEEDED, 99L, 2L, T0.plusSeconds(2));

        assertTrue(repository.recordTransition(first));
        assertFalse(repository.recordTransition(second));
        assertEquals(1, repository.history("run-1").size());
        assertEquals(10L, repository.history("run-1").get(0).durationMillis());
    }

    @Test
    void resumeReadsLastSuccessfulStage() {
        repository.createRun("run-1", T0);
        repository.recordTransition(
                new StageTransition("run-1", "build", StageOutcome.SUCCEEDED, 5L, 1L, T0.plusSeconds(1)));
        repository.recordTransition(
                new StageTransition("run-1", "test", StageOutcome.FAILED, 7L, 2L, T0.plusSeconds(2)));

        Optional<StageTransition> last = repository.lastSuccessfulStage("run-1");
        assertTrue(last.isPresent());
        assertEquals("build", last.get().stage());
    }

    @Test
    void stalledRunIsMarkedFailed() {
        repository.createRun("run-1", T0);
        List<String> marked = repository.markStalledRuns(Duration.ofMinutes(5), T0.plus(Duration.ofMinutes(10)));

        assertEquals(List.of("run-1"), marked);
        assertEquals(Optional.of(RunStatus.FAILED), repository.status("run-1"));
    }

    @Test
    void freshRunIsNotMarkedStalled() {
        repository.createRun("run-1", T0);
        repository.heartbeat("run-1", T0.plus(Duration.ofMinutes(9)));

        List<String> marked = repository.markStalledRuns(Duration.ofMinutes(5), T0.plus(Duration.ofMinutes(10)));
        assertTrue(marked.isEmpty());
        assertEquals(Optional.of(RunStatus.RUNNING), repository.status("run-1"));
    }

    @Test
    void markFailedIsGuardedByExpectedStatus() {
        repository.createRun("run-1", T0);
        assertTrue(repository.markFailed("run-1", RunStatus.RUNNING, "boom", T0.plusSeconds(1)));
        assertFalse(repository.markFailed("run-1", RunStatus.RUNNING, "again", T0.plusSeconds(2)));
        assertEquals(Optional.of(RunStatus.FAILED), repository.status("run-1"));
    }
}
