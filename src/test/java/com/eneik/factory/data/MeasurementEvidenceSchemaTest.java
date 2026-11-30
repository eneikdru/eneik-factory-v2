package com.eneik.factory.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Focused schema test for the measurement evidence migration.
 *
 * <p>Runs the reserved migration against an in-memory H2 database and asserts the
 * acceptance criteria for pool dispatch attempts and Shadow A/B outcomes.</p>
 */
class MeasurementEvidenceSchemaTest {

    private static final String MIGRATION_RESOURCE =
            "/db/migration/V20261129223435304__create_measurement_evidence_schema.sql";

    private Connection connection;

    @BeforeEach
    void setUp() throws SQLException, IOException {
        connection = DriverManager.getConnection("jdbc:h2:mem:evidence;DB_CLOSE_DELAY=-1");
        try (Statement statement = connection.createStatement()) {
            statement.execute("RUNSCRIPT FROM 'classpath:" + MIGRATION_RESOURCE + "'");
        }
    }

    @AfterEach
    void tearDown() throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute("DROP ALL OBJECTS");
        }
        connection.close();
    }

    @Test
    void dispatchAttemptStoresWorkerDurationOutcomeAndConfigurationVersion() throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute("INSERT INTO configuration_window "
                    + "(configuration_version, opened_at, closed_at, complete) "
                    + "VALUES ('cfg-1', TIMESTAMP '2026-11-29 22:00:00+00', "
                    + "TIMESTAMP '2026-11-29 23:00:00+00', TRUE)");
            statement.execute("INSERT INTO pool_dispatch_attempt "
                    + "(task_identity, worker_id, configuration_version, started_at, "
                    + "finished_at, duration_millis, outcome, attempt_number) "
                    + "VALUES ('task-1', 'worker-7', 'cfg-1', "
                    + "TIMESTAMP '2026-11-29 22:10:00+00', TIMESTAMP '2026-11-29 22:10:05+00', "
                    + "5000, 'SUCCEEDED', 1)");
        }

        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT worker_id, duration_millis, outcome, configuration_version "
                             + "FROM pool_dispatch_attempt WHERE task_identity = 'task-1'")) {
            assertTrue(rs.next());
            assertEquals("worker-7", rs.getString("worker_id"));
            assertEquals(5000L, rs.getLong("duration_millis"));
            assertEquals("SUCCEEDED", rs.getString("outcome"));
            assertEquals("cfg-1", rs.getString("configuration_version"));
        }
    }

    @Test
    void abArmsShareCorrelationIdAndTaskInputReference() throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute("INSERT INTO configuration_window "
                    + "(configuration_version, opened_at, closed_at, complete) "
                    + "VALUES ('cfg-1', TIMESTAMP '2026-11-29 22:00:00+00', "
                    + "TIMESTAMP '2026-11-29 23:00:00+00', TRUE)");
            statement.execute("INSERT INTO ab_arm_outcome "
                    + "(correlation_id, task_input_reference, arm, worker_id, "
                    + "configuration_version, started_at, finished_at, duration_millis, outcome) "
                    + "VALUES ('corr-1', 'input-ref-42', 'A', 'worker-a', 'cfg-1', "
                    + "TIMESTAMP '2026-11-29 22:10:00+00', TIMESTAMP '2026-11-29 22:10:04+00', "
                    + "4000, 'SUCCEEDED')");
            statement.execute("INSERT INTO ab_arm_outcome "
                    + "(correlation_id, task_input_reference, arm, worker_id, "
                    + "configuration_version, started_at, finished_at, duration_millis, outcome) "
                    + "VALUES ('corr-1', 'input-ref-42', 'B', 'worker-b', 'cfg-1', "
                    + "TIMESTAMP '2026-11-29 22:10:00+00', TIMESTAMP '2026-11-29 22:10:06+00', "
                    + "6000, 'FAILED')");
        }

        List<String> inputRefs = new ArrayList<>();
        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT task_input_reference FROM ab_arm_outcome "
                             + "WHERE correlation_id = 'corr-1' ORDER BY arm")) {
            while (rs.next()) {
                inputRefs.add(rs.getString("task_input_reference"));
            }
        }
        assertEquals(2, inputRefs.size());
        assertEquals(inputRefs.get(0), inputRefs.get(1));
    }

    @Test
    void requeuedAttemptsLinkToSingleTaskIdentity() throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute("INSERT INTO configuration_window "
                    + "(configuration_version, opened_at, closed_at, complete) "
                    + "VALUES ('cfg-1', TIMESTAMP '2026-11-29 22:00:00+00', "
                    + "TIMESTAMP '2026-11-29 23:00:00+00', TRUE)");
            statement.execute("INSERT INTO pool_dispatch_attempt "
                    + "(task_identity, worker_id, configuration_version, started_at, "
                    + "finished_at, duration_millis, outcome, attempt_number) "
                    + "VALUES ('task-9', 'worker-1', 'cfg-1', "
                    + "TIMESTAMP '2026-11-29 22:10:00+00', TIMESTAMP '2026-11-29 22:10:02+00', "
                    + "2000, 'FAILED', 1)");
            statement.execute("INSERT INTO pool_dispatch_attempt "
                    + "(task_identity, worker_id, configuration_version, started_at, "
                    + "finished_at, duration_millis, outcome, attempt_number) "
                    + "VALUES ('task-9', 'worker-2', 'cfg-1', "
                    + "TIMESTAMP '2026-11-29 22:11:00+00', TIMESTAMP '2026-11-29 22:11:03+00', "
                    + "3000, 'SUCCEEDED', 2)");
        }

        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT COUNT(*) AS attempts FROM pool_dispatch_attempt "
                             + "WHERE task_identity = 'task-9'")) {
            assertTrue(rs.next());
            assertEquals(2, rs.getInt("attempts"));
        }
    }

    @Test
    void calibrationQueryReturnsOnlyCompleteConfigurationWindows() throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute("INSERT INTO configuration_window "
                    + "(configuration_version, opened_at, closed_at, complete) "
                    + "VALUES ('cfg-complete', TIMESTAMP '2026-11-29 22:00:00+00', "
                    + "TIMESTAMP '2026-11-29 23:00:00+00', TRUE)");
            statement.execute("INSERT INTO configuration_window "
                    + "(configuration_version, opened_at, closed_at, complete) "
                    + "VALUES ('cfg-open', TIMESTAMP '2026-11-29 23:00:00+00', NULL, FALSE)");
            statement.execute("INSERT INTO pool_dispatch_attempt "
                    + "(task_identity, worker_id, configuration_version, started_at, "
                    + "finished_at, duration_millis, outcome, attempt_number) "
                    + "VALUES ('task-a', 'worker-1', 'cfg-complete', "
                    + "TIMESTAMP '2026-11-29 22:10:00+00', TIMESTAMP '2026-11-29 22:10:02+00', "
                    + "2000, 'SUCCEEDED', 1)");
            statement.execute("INSERT INTO pool_dispatch_attempt "
                    + "(task_identity, worker_id, configuration_version, started_at, "
                    + "finished_at, duration_millis, outcome, attempt_number) "
                    + "VALUES ('task-b', 'worker-2', 'cfg-open', "
                    + "TIMESTAMP '2026-11-29 23:10:00+00', TIMESTAMP '2026-11-29 23:10:02+00', "
                    + "2000, 'SUCCEEDED', 1)");
        }

        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT a.task_identity FROM pool_dispatch_attempt a "
                             + "JOIN configuration_window w "
                             + "ON a.configuration_version = w.configuration_version "
                             + "WHERE w.complete = TRUE")) {
            assertTrue(rs.next());
            assertEquals("task-a", rs.getString("task_identity"));
            assertTrue(!rs.next());
        }
    }

    @Test
    void migrationResourceIsPresent() {
        try (InputStream stream = getClass().getResourceAsStream(MIGRATION_RESOURCE)) {
            assertNotNull(stream);
            String sql = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
            assertTrue(sql.contains("pool_dispatch_attempt"));
            assertTrue(sql.contains("ab_arm_outcome"));
            assertTrue(sql.contains("configuration_window"));
        } catch (IOException e) {
            throw new AssertionError("Unable to read migration resource", e);
        }
    }
}
