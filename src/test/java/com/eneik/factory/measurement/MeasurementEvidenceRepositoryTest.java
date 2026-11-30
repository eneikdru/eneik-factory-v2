package com.eneik.factory.measurement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class MeasurementEvidenceRepositoryTest {

    private Connection connection;
    private MeasurementEvidenceRepository repository;

    @BeforeEach
    void setUp() throws Exception {
        connection = DriverManager.getConnection("jdbc:h2:mem:evidence;DB_CLOSE_DELAY=-1");
        try (Statement st = connection.createStatement()) {
            st.execute("DROP ALL OBJECTS");
            st.execute("CREATE TABLE measurement_config_version ("
                    + "config_version VARCHAR(64) PRIMARY KEY, created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP, "
                    + "window_started_at TIMESTAMP NULL, window_closed_at TIMESTAMP NULL)");
            st.execute("CREATE TABLE measurement_task_identity ("
                    + "task_identity_id VARCHAR(64) PRIMARY KEY, task_input_ref VARCHAR(255) NOT NULL, "
                    + "created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP)");
            st.execute("CREATE TABLE measurement_dispatch_attempt ("
                    + "attempt_id VARCHAR(64) PRIMARY KEY, task_identity_id VARCHAR(64) NOT NULL, "
                    + "worker_id VARCHAR(128) NOT NULL, config_version VARCHAR(64) NOT NULL, "
                    + "correlation_id VARCHAR(64) NULL, ab_arm VARCHAR(16) NULL, attempt_number INTEGER NOT NULL, "
                    + "started_at TIMESTAMP NOT NULL, duration_ms BIGINT NULL, outcome VARCHAR(32) NOT NULL)");
        }
        repository = new MeasurementEvidenceRepository(connection);
    }

    @Test
    void dispatchRecordStoresWorkerDurationOutcomeAndConfigVersion() throws Exception {
        repository.registerConfigVersion("cfg-1", Instant.parse("2026-01-01T00:00:00Z"));
        repository.registerTaskIdentity("task-1", "input-ref-1");
        repository.recordAttempt(new MeasurementEvidenceRepository.DispatchAttempt(
                "att-1", "task-1", "worker-7", "cfg-1", null, null, 1,
                Instant.parse("2026-01-01T00:00:01Z"), null, "RUNNING"));

        assertTrue(repository.completeAttempt("att-1", "SUCCEEDED", 1234L));

        List<MeasurementEvidenceRepository.DispatchAttempt> attempts = repository.findAttemptsForTask("task-1");
        assertEquals(1, attempts.size());
        MeasurementEvidenceRepository.DispatchAttempt stored = attempts.get(0);
        assertEquals("worker-7", stored.workerId());
        assertEquals("cfg-1", stored.configVersion());
        assertEquals("SUCCEEDED", stored.outcome());
        assertNotNull(stored.durationMs());
        assertEquals(1234L, stored.durationMs().longValue());
    }

    @Test
    void requeuedAttemptsShareOneTaskIdentity() throws Exception {
        repository.registerConfigVersion("cfg-1", Instant.parse("2026-01-01T00:00:00Z"));
        repository.registerTaskIdentity("task-1", "input-ref-1");
        repository.recordAttempt(new MeasurementEvidenceRepository.DispatchAttempt(
                "att-1", "task-1", "worker-1", "cfg-1", null, null, 1,
                Instant.parse("2026-01-01T00:00:01Z"), 500L, "FAILED"));
        repository.recordAttempt(new MeasurementEvidenceRepository.DispatchAttempt(
                "att-2", "task-1", "worker-2", "cfg-1", null, null, 2,
                Instant.parse("2026-01-01T00:00:02Z"), 700L, "SUCCEEDED"));

        List<MeasurementEvidenceRepository.DispatchAttempt> attempts = repository.findAttemptsForTask("task-1");
        assertEquals(2, attempts.size());
        assertEquals("worker-1", attempts.get(0).workerId());
        assertEquals("worker-2", attempts.get(1).workerId());
    }

    @Test
    void abArmsShareCorrelationIdAndInputReference() throws Exception {
        repository.registerConfigVersion("cfg-1", Instant.parse("2026-01-01T00:00:00Z"));
        repository.registerTaskIdentity("task-1", "input-ref-1");
        repository.recordAttempt(new MeasurementEvidenceRepository.DispatchAttempt(
                "att-a", "task-1", "worker-a", "cfg-1", "corr-1", "A", 1,
                Instant.parse("2026-01-01T00:00:01Z"), 100L, "SUCCEEDED"));
        repository.recordAttempt(new MeasurementEvidenceRepository.DispatchAttempt(
                "att-b", "task-1", "worker-b", "cfg-1", "corr-1", "B", 2,
                Instant.parse("2026-01-01T00:00:01Z"), 200L, "FAILED"));

        List<MeasurementEvidenceRepository.DispatchAttempt> run = repository.findAbRun("corr-1");
        assertEquals(2, run.size());
        assertEquals("A", run.get(0).abArm());
        assertEquals("B", run.get(1).abArm());
        assertEquals(run.get(0).taskIdentityId(), run.get(1).taskIdentityId());
    }

    @Test
    void calibrationReturnsOnlyCompleteConfigurationWindows() throws Exception {
        repository.registerConfigVersion("cfg-open", Instant.parse("2026-01-01T00:00:00Z"));
        repository.registerConfigVersion("cfg-closed", Instant.parse("2026-01-01T00:00:00Z"));
        repository.closeConfigWindow("cfg-closed", Instant.parse("2026-01-02T00:00:00Z"));
        repository.registerTaskIdentity("task-1", "input-ref-1");
        repository.recordAttempt(new MeasurementEvidenceRepository.DispatchAttempt(
                "att-open", "task-1", "worker-1", "cfg-open", null, null, 1,
                Instant.parse("2026-01-01T00:00:01Z"), 100L, "SUCCEEDED"));
        repository.recordAttempt(new MeasurementEvidenceRepository.DispatchAttempt(
                "att-closed", "task-1", "worker-2", "cfg-closed", null, null, 2,
                Instant.parse("2026-01-01T00:00:02Z"), 200L, "SUCCEEDED"));

        List<MeasurementEvidenceRepository.DispatchAttempt> evidence = repository.findCalibrationEvidence();
        assertEquals(1, evidence.size());
        assertEquals("cfg-closed", evidence.get(0).configVersion());
    }

    @Test
    void completeAttemptIsAtomicallyGuardedAgainstDoubleCompletion() throws Exception {
        repository.registerConfigVersion("cfg-1", Instant.parse("2026-01-01T00:00:00Z"));
        repository.registerTaskIdentity("task-1", "input-ref-1");
        repository.recordAttempt(new MeasurementEvidenceRepository.DispatchAttempt(
                "att-1", "task-1", "worker-1", "cfg-1", null, null, 1,
                Instant.parse("2026-01-01T00:00:01Z"), null, "RUNNING"));

        assertTrue(repository.completeAttempt("att-1", "SUCCEEDED", 100L));
        assertFalse(repository.completeAttempt("att-1", "FAILED", 200L));

        List<MeasurementEvidenceRepository.DispatchAttempt> attempts = repository.findAttemptsForTask("task-1");
        assertEquals("SUCCEEDED", attempts.get(0).outcome());
        assertEquals(100L, attempts.get(0).durationMs().longValue());
    }
}
