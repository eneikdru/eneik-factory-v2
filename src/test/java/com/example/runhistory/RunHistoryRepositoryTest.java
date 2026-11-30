package com.example.runhistory;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.Connection;
import java.sql.Statement;
import java.time.Instant;
import java.util.Optional;
import javax.sql.DataSource;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class RunHistoryRepositoryTest {

    private static final Instant BASE = Instant.parse("2026-01-01T00:00:00Z");

    private DataSource dataSource;
    private RunHistoryRepository repository;

    @BeforeEach
    void setUp() throws Exception {
        JdbcDataSource ds = new JdbcDataSource();
        ds.setURL("jdbc:h2:mem:runhistory;DB_CLOSE_DELAY=-1");
        ds.setUser("sa");
        ds.setPassword("");
        dataSource = ds;
        try (Connection c = ds.getConnection(); Statement s = c.createStatement()) {
            s.execute("DROP ALL OBJECTS");
            s.execute("CREATE TABLE run (id VARCHAR(64) PRIMARY KEY, status VARCHAR(32) NOT NULL, "
                    + "current_stage VARCHAR(128), last_heartbeat TIMESTAMP NOT NULL, "
                    + "failure_reason VARCHAR(512), created_at TIMESTAMP NOT NULL, "
                    + "updated_at TIMESTAMP NOT NULL, version BIGINT NOT NULL DEFAULT 0)");
            s.execute("CREATE TABLE stage_transition (id BIGINT AUTO_INCREMENT PRIMARY KEY, "
                    + "run_id VARCHAR(64) NOT NULL, stage VARCHAR(128) NOT NULL, outcome VARCHAR(32) NOT NULL, "
                    + "duration_ms BIGINT NOT NULL, recorded_at TIMESTAMP NOT NULL)");
        }
        repository = new RunHistoryRepository(ds);
    }

    @Test
    void recordsTransitionAndAdvancesStage() throws Exception {
        repository.createRun("run-1", BASE);
        boolean recorded = repository.recordTransition(
                new StageTransition("run-1", "build", StageOutcome.SUCCEEDED, 120L, BASE.plusSeconds(1)), 0L);

        assertTrue(recorded);
        assertEquals(1L, repository.currentVersion("run-1"));
        assertEquals(Optional.of("build"), repository.lastSuccessfulStage("run-1"));
    }

    @Test
    void compareAndSwapRejectsStaleWriter() throws Exception {
        repository.createRun("run-2", BASE);
        assertTrue(repository.recordTransition(
                new StageTransition("run-2", "build", StageOutcome.SUCCEEDED, 10L, BASE.plusSeconds(1)), 0L));

        boolean stale = repository.recordTransition(
                new StageTransition("run-2", "test", StageOutcome.SUCCEEDED, 10L, BASE.plusSeconds(2)), 0L);

        assertFalse(stale);
        assertEquals(1L, repository.currentVersion("run-2"));
        assertEquals(Optional.of("build"), repository.lastSuccessfulStage("run-2"));
    }

    @Test
    void marksRunFailedWhenHeartbeatExceedsTimeout() throws Exception {
        repository.createRun("run-3", BASE);
        boolean stalled = repository.markStalled("run-3", BASE.plusSeconds(600), 300_000L);

        assertTrue(stalled);
        assertFalse(repository.markStalled("run-3", BASE.plusSeconds(900), 300_000L));
    }
}
