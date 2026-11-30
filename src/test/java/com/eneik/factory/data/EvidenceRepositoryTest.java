package com.eneik.factory.data;

import com.eneik.factory.evidence.AbArmOutcome;
import com.eneik.factory.evidence.DispatchAttempt;
import com.eneik.factory.evidence.EvidenceRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Focused storage test for the measurement-evidence baseline.
 *
 * <p>Runs against an in-memory H2 database whose schema is created from the
 * same column definitions the evidence baseline migration declares, so the
 * repository's SQL contract is verified without a live Postgres instance.</p>
 */
class EvidenceRepositoryTest {

    private static final Instant T0 = Instant.parse("2026-01-01T00:00:00Z");

    private Connection connection;
    private EvidenceRepository repository;

    @BeforeEach
    void setUp() throws Exception {
        connection = DriverManager.getConnection("jdbc:h2:mem:evidence;DB_CLOSE_DELAY=-1");
        try (Statement ddl = connection.createStatement()) {
            ddl.execute("CREATE TABLE evidence_dispatch_attempt ("
                    + "attempt_id VARCHAR(64) PRIMARY KEY, "
                    + "task_identity VARCHAR(64) NOT NULL, "
                    + "worker_id VARCHAR(64) NOT NULL, "
                    + "config_version VARCHAR(64) NOT NULL, "
                    + "attempt_no INT NOT NULL, "
                    + "started_at TIMESTAMP NOT NULL, "
                    + "finished_at TIMESTAMP, "
                    + "duration_millis BIGINT, "
                    + "outcome VARCHAR(16) NOT NULL)");
            ddl.execute("CREATE TABLE evidence_ab_arm_outcome ("
                    + "correlation_id VARCHAR(64) NOT NULL, "
                    + "arm VARCHAR(16) NOT NULL, "
                    + "attempt_id VARCHAR(64) NOT NULL, "
                    + "outcome VARCHAR(16) NOT NULL, "
                    + "PRIMARY KEY (correlation_id, arm))");
        }
        repository = new EvidenceRepository(connection);
    }

    @AfterEach
    void tearDown() throws Exception {
        try (Statement drop = connection.createStatement()) {
            drop.execute("DROP ALL OBJECTS");
        }
        connection.close();
    }

    @Test
    void storesWorkerDurationOutcomeAndConfigVersion() throws Exception {
        repository.saveDispatchAttempt(new DispatchAttempt(
                "att-1", "task-1", "worker-7", "cfg-3", 1,
                T0, T0.plusSeconds(4), 4000L, DispatchAttempt.Outcome.SUCCEEDED));

        List<DispatchAttempt> stored = repository.findAttemptsByTaskIdentity("task-1");
        assertEquals(1, stored.size());
        DispatchAttempt attempt = stored.get(0);
        assertEquals("worker-7", attempt.workerId());
        assertEquals(4000L, attempt.durationMillis());
        assertEquals(DispatchAttempt.Outcome.SUCCEEDED, attempt.outcome());
        assertEquals("cfg-3", attempt.configVersion());
    }

    @Test
    void repeatedWriteOfSameAttemptIsIdempotent() throws Exception {
        DispatchAttempt attempt = new DispatchAttempt(
                "att-1", "task-1", "worker-7", "cfg-3", 1,
                T0, T0.plusSeconds(1), 1000L, DispatchAttempt.Outcome.SUCCEEDED);
        repository.saveDispatchAttempt(attempt);
        repository.saveDispatchAttempt(attempt);

        assertEquals(1, repository.findAttemptsByTaskIdentity("task-1").size());
    }

    @Test
    void requeuedTaskLinksBothAttemptsToOneIdentity() throws Exception {
        repository.saveDispatchAttempt(new DispatchAttempt(
                "att-1", "task-9", "worker-a", "cfg-1", 1,
                T0, T0.plusSeconds(2), 2000L, DispatchAttempt.Outcome.REQUEUED));
        repository.saveDispatchAttempt(new DispatchAttempt(
                "att-2", "task-9", "worker-b", "cfg-1", 2,
                T0.plusSeconds(3), T0.plusSeconds(6), 3000L, DispatchAttempt.Outcome.SUCCEEDED));

        List<DispatchAttempt> attempts = repository.findAttemptsByTaskIdentity("task-9");
        assertEquals(2, attempts.size());
        assertEquals("att-1", attempts.get(0).attemptId());
        assertEquals("att-2", attempts.get(1).attemptId());
        assertEquals(attempts.get(0).taskIdentity(), attempts.get(1).taskIdentity());
    }

    @Test
    void bothAbArmsShareCorrelationId() throws Exception {
        repository.saveAbArmOutcome(new AbArmOutcome(
                "corr-1", AbArmOutcome.Arm.CONTROL, "att-c", DispatchAttempt.Outcome.SUCCEEDED));
        repository.saveAbArmOutcome(new AbArmOutcome(
                "corr-1", AbArmOutcome.Arm.TREATMENT, "att-t", DispatchAttempt.Outcome.FAILED));

        List<AbArmOutcome> outcomes = repository.findAbArmOutcomes("corr-1");
        assertEquals(2, outcomes.size());
        assertTrue(outcomes.stream().allMatch(o -> "corr-1".equals(o.correlationId())));
    }

    @Test
    void calibrationQueryExcludesIncompleteConfigurationWindows() throws Exception {
        repository.saveDispatchAttempt(new DispatchAttempt(
                "att-1", "task-1", "worker-a", "cfg-complete", 1,
                T0, T0.plusSeconds(1), 1000L, DispatchAttempt.Outcome.SUCCEEDED));
        repository.saveDispatchAttempt(new DispatchAttempt(
                "att-2", "task-2", "worker-b", "cfg-open", 1,
                T0, T0.plusSeconds(1), 1000L, DispatchAttempt.Outcome.REQUEUED));

        List<DispatchAttempt> evidence = repository.findCalibrationEvidence();
        assertEquals(1, evidence.size());
        assertEquals("cfg-complete", evidence.get(0).configVersion());
    }
}
