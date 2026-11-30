package com.eneik.factory.measurement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.eneik.factory.measurement.MeasurementEvidenceRepository.AbArmRecord;
import com.eneik.factory.measurement.MeasurementEvidenceRepository.DispatchRecord;
import com.eneik.factory.measurement.MeasurementEvidenceRepository.Outcome;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Focused verification of the measurement evidence repository against an
 * in-memory H2 database created with the same DDL as the Flyway migration.
 */
class MeasurementEvidenceRepositoryTest {

    private static final Instant FIXED_NOW = Instant.parse("2026-11-29T22:34:35Z");

    private MeasurementEvidenceRepository repository;

    @BeforeEach
    void setUp() throws Exception {
        String url = "jdbc:h2:mem:evidence-" + System.nanoTime() + ";DB_CLOSE_DELAY=-1";
        try (Connection connection = DriverManager.getConnection(url, "sa", "");
             Statement statement = connection.createStatement()) {
            statement.execute("CREATE TABLE measurement_configuration ("
                    + "configuration_version VARCHAR(64) PRIMARY KEY, "
                    + "window_started_at TIMESTAMP WITH TIME ZONE NOT NULL, "
                    + "window_closed_at TIMESTAMP WITH TIME ZONE, "
                    + "description VARCHAR(512))");
            statement.execute("CREATE TABLE measurement_dispatch ("
                    + "id BIGINT AUTO_INCREMENT PRIMARY KEY, "
                    + "task_identity VARCHAR(128) NOT NULL, "
                    + "correlation_id VARCHAR(128) NOT NULL, "
                    + "worker_id VARCHAR(128) NOT NULL, "
                    + "configuration_version VARCHAR(64) NOT NULL, "
                    + "task_input_ref VARCHAR(512) NOT NULL, "
                    + "attempt_number INTEGER NOT NULL DEFAULT 1, "
                    + "outcome VARCHAR(16) NOT NULL, "
                    + "duration_millis BIGINT NOT NULL, "
                    + "recorded_at TIMESTAMP WITH TIME ZONE NOT NULL)");
            statement.execute("CREATE TABLE measurement_ab_arm ("
                    + "id BIGINT AUTO_INCREMENT PRIMARY KEY, "
                    + "correlation_id VARCHAR(128) NOT NULL, "
                    + "arm VARCHAR(8) NOT NULL, "
                    + "task_input_ref VARCHAR(512) NOT NULL, "
                    + "worker_id VARCHAR(128) NOT NULL, "
                    + "configuration_version VARCHAR(64) NOT NULL, "
                    + "outcome VARCHAR(16) NOT NULL, "
                    + "duration_millis BIGINT NOT NULL, "
                    + "recorded_at TIMESTAMP WITH TIME ZONE NOT NULL, "
                    + "UNIQUE (correlation_id, arm))");
            statement.execute("INSERT INTO measurement_configuration "
                    + "(configuration_version, window_started_at, window_closed_at) "
                    + "VALUES ('cfg-1', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)");
            statement.execute("INSERT INTO measurement_configuration "
                    + "(configuration_version, window_started_at, window_closed_at) "
                    + "VALUES ('cfg-open', CURRENT_TIMESTAMP, NULL)");
        }
        repository = new MeasurementEvidenceRepository(new SimpleDataSource(url));
    }

    @Test
    void recordsDispatchWithWorkerDurationOutcomeAndConfiguration() {
        repository.recordDispatch(new DispatchRecord(
                "task-1", "corr-1", "worker-7", "cfg-1", "input-ref-1",
                1, Outcome.SUCCESS, 1234L, FIXED_NOW));

        List<DispatchRecord> evidence = repository.findCompleteWindowEvidence("cfg-1");
        assertEquals(1, evidence.size());
        DispatchRecord stored = evidence.get(0);
        assertEquals("worker-7", stored.workerId());
        assertEquals(1234L, stored.durationMillis());
        assertEquals(Outcome.SUCCESS, stored.outcome());
        assertEquals("cfg-1", stored.configurationVersion());
    }

    @Test
    void linksRequeuedAttemptsToOneTaskIdentity() {
        repository.recordDispatch(new DispatchRecord(
                "task-9", "corr-9a", "worker-1", "cfg-1", "input-ref-9",
                1, Outcome.REQUEUED, 500L, FIXED_NOW));
        repository.recordDispatch(new DispatchRecord(
                "task-9", "corr-9b", "worker-2", "cfg-1", "input-ref-9",
                2, Outcome.SUCCESS, 700L, FIXED_NOW));

        List<DispatchRecord> evidence = repository.findCompleteWindowEvidence("cfg-1");
        assertEquals(2, evidence.size());
        assertTrue(evidence.stream().allMatch(r -> "task-9".equals(r.taskIdentity())));
    }

    @Test
    void storesBothAbArmsUnderOneCorrelationId() {
        repository.recordAbArm(new AbArmRecord(
                "corr-ab", "A", "input-ref-ab", "worker-a", "cfg-1",
                Outcome.SUCCESS, 100L, FIXED_NOW));
        repository.recordAbArm(new AbArmRecord(
                "corr-ab", "B", "input-ref-ab", "worker-b", "cfg-1",
                Outcome.FAILURE, 200L, FIXED_NOW));

        assertThrows(MeasurementEvidenceException.class, () -> repository.recordAbArm(
                new AbArmRecord("corr-ab", "A", "input-ref-ab", "worker-c", "cfg-1",
                        Outcome.SUCCESS, 300L, FIXED_NOW)));
    }

    @Test
    void excludesEvidenceFromIncompleteConfigurationWindow() {
        repository.recordDispatch(new DispatchRecord(
                "task-open", "corr-open", "worker-3", "cfg-open", "input-ref-open",
                1, Outcome.SUCCESS, 42L, FIXED_NOW));

        assertTrue(repository.findCompleteWindowEvidence("cfg-open").isEmpty());
    }

    /** Minimal DataSource over DriverManager, avoiding extra test dependencies. */
    private static final class SimpleDataSource implements javax.sql.DataSource {

        private final String url;

        SimpleDataSource(String url) {
            this.url = url;
        }

        @Override
        public Connection getConnection() throws java.sql.SQLException {
            return DriverManager.getConnection(url, "sa", "");
        }

        @Override
        public Connection getConnection(String username, String password) throws java.sql.SQLException {
            return DriverManager.getConnection(url, username, password);
        }

        @Override
        public java.io.PrintWriter getLogWriter() {
            return null;
        }

        @Override
        public void setLogWriter(java.io.PrintWriter out) {
            // no-op
        }

        @Override
        public void setLoginTimeout(int seconds) {
            // no-op
        }

        @Override
        public int getLoginTimeout() {
            return 0;
        }

        @Override
        public java.util.logging.Logger getParentLogger() {
            return java.util.logging.Logger.getGlobal();
        }

        @Override
        public <T> T unwrap(Class<T> iface) throws java.sql.SQLException {
            if (iface.isInstance(this)) {
                return iface.cast(this);
            }
            throw new java.sql.SQLException("Not a wrapper for " + iface);
        }

        @Override
        public boolean isWrapperFor(Class<?> iface) {
            return iface.isInstance(this);
        }
    }
}
