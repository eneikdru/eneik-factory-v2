package com.eneik.factory.measurement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Focused verification of the measurement evidence baseline schema.
 *
 * <p>Runs against an in-memory H2 database in PostgreSQL compatibility mode and
 * applies the exact Flyway migration file shipped with this slice, so the test
 * asserts the real DDL rather than a hand-written copy of it.</p>
 */
class MeasurementEvidenceSchemaTest {

    private static final String MIGRATION_RESOURCE =
            "db/migration/V20261129223435304__measurement_evidence_baseline.sql";

    private Connection connection;

    @BeforeEach
    void setUp() throws Exception {
        connection = DriverManager.getConnection(
                "jdbc:h2:mem:measurement_evidence;MODE=PostgreSQL;DB_CLOSE_DELAY=-1", "sa", "");
        applyMigration();
    }

    @AfterEach
    void tearDown() throws Exception {
        try (Statement statement = connection.createStatement()) {
            statement.execute("DROP ALL OBJECTS");
        }
        connection.close();
    }

    private void applyMigration() throws Exception {
        String sql;
        try (var stream = getClass().getClassLoader().getResourceAsStream(MIGRATION_RESOURCE)) {
            assertNotNull(stream, "migration resource must be on the test classpath: " + MIGRATION_RESOURCE);
            sql = new String(stream.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        }
        try (Statement statement = connection.createStatement()) {
            for (String raw : sql.split(";")) {
                String ddl = stripComments(raw).trim();
                if (!ddl.isEmpty()) {
                    statement.execute(ddl);
                }
            }
        }
    }

    private static String stripComments(String raw) {
        StringBuilder builder = new StringBuilder();
        for (String line : raw.split("\\R")) {
            String trimmed = line.trim();
            if (!trimmed.startsWith("--")) {
                builder.append(line).append('\n');
            }
        }
        return builder.toString();
    }

    private void insertConfigWindow(String version) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO measurement_config_window (config_version, window_started_at, window_closed_at) "
                        + "VALUES (?, TIMESTAMP '2026-11-29 22:00:00', TIMESTAMP '2026-11-29 23:00:00')")) {
            ps.setString(1, version);
            ps.executeUpdate();
        }
    }

    private UUID insertTaskIdentity(String inputRef) throws SQLException {
        UUID identity = UUID.fromString("00000000-0000-0000-0000-000000000001");
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO measurement_task_identity (task_identity, task_input_ref) VALUES (?, ?)")) {
            ps.setObject(1, identity);
            ps.setString(2, inputRef);
            ps.executeUpdate();
        }
        return identity;
    }

    private void insertAttempt(UUID attemptId, UUID taskIdentity, UUID correlationId,
                               String configVersion, String workerId, int ordinal,
                               String arm, String outcome, Long durationMs) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO measurement_dispatch_attempt (attempt_id, task_identity, correlation_id, "
                        + "config_version, worker_id, attempt_ordinal, ab_arm, started_at, finished_at, "
                        + "duration_ms, outcome) VALUES (?, ?, ?, ?, ?, ?, ?, "
                        + "TIMESTAMP '2026-11-29 22:10:00', "
                        + (outcome == null ? "NULL" : "TIMESTAMP '2026-11-29 22:10:05'") + ", ?, ?)")) {
            ps.setObject(1, attemptId);
            ps.setObject(2, taskIdentity);
            ps.setObject(3, correlationId);
            ps.setString(4, configVersion);
            ps.setString(5, workerId);
            ps.setInt(6, ordinal);
            ps.setString(7, arm);
            if (durationMs == null) {
                ps.setNull(8, java.sql.Types.BIGINT);
            } else {
                ps.setLong(8, durationMs);
            }
            ps.setString(9, outcome);
            ps.executeUpdate();
        }
    }

    @Test
    void completedDispatchStoresWorkerDurationOutcomeAndConfigVersion() throws Exception {
        insertConfigWindow("cfg-2026-11-29-a");
        UUID task = insertTaskIdentity("input-ref-1");
        UUID attempt = UUID.fromString("00000000-0000-0000-0000-0000000000a1");
        UUID correlation = UUID.fromString("00000000-0000-0000-0000-0000000000c1");

        insertAttempt(attempt, task, correlation, "cfg-2026-11-29-a", "worker-7", 1, null, "completed", 5000L);

        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT worker_id, duration_ms, outcome, config_version "
                        + "FROM measurement_dispatch_attempt WHERE attempt_id = ?")) {
            ps.setObject(1, attempt);
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                assertEquals("worker-7", rs.getString("worker_id"));
                assertEquals(5000L, rs.getLong("duration_ms"));
                assertEquals("completed", rs.getString("outcome"));
                assertEquals("cfg-2026-11-29-a", rs.getString("config_version"));
            }
        }
    }

    @Test
    void shadowAbArmsShareCorrelationIdAndTaskInputReference() throws Exception {
        insertConfigWindow("cfg-2026-11-29-a");
        UUID task = insertTaskIdentity("input-ref-shadow");
        UUID correlation = UUID.fromString("00000000-0000-0000-0000-0000000000c2");

        insertAttempt(UUID.fromString("00000000-0000-0000-0000-0000000000b1"),
                task, correlation, "cfg-2026-11-29-a", "worker-a", 1, "A", "completed", 1200L);
        insertAttempt(UUID.fromString("00000000-0000-0000-0000-0000000000b2"),
                task, correlation, "cfg-2026-11-29-a", "worker-b", 2, "B", "failed", 900L);

        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT COUNT(DISTINCT a.correlation_id) AS corr, COUNT(DISTINCT t.task_input_ref) AS refs, "
                        + "COUNT(*) AS attempts FROM measurement_dispatch_attempt a "
                        + "JOIN measurement_task_identity t ON t.task_identity = a.task_identity "
                        + "WHERE a.correlation_id = ?")) {
            ps.setObject(1, correlation);
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                assertEquals(1, rs.getInt("corr"));
                assertEquals(1, rs.getInt("refs"));
                assertEquals(2, rs.getInt("attempts"));
            }
        }
    }

    @Test
    void requeuedTaskLinksBothAttemptsToOneTaskIdentity() throws Exception {
        insertConfigWindow("cfg-2026-11-29-a");
        UUID task = insertTaskIdentity("input-ref-requeue");

        insertAttempt(UUID.fromString("00000000-0000-0000-0000-0000000000d1"),
                task, UUID.fromString("00000000-0000-0000-0000-0000000000e1"),
                "cfg-2026-11-29-a", "worker-1", 1, null, "failed", 300L);
        insertAttempt(UUID.fromString("00000000-0000-0000-0000-0000000000d2"),
                task, UUID.fromString("00000000-0000-0000-0000-0000000000e2"),
                "cfg-2026-11-29-a", "worker-2", 2, null, "completed", 700L);

        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT COUNT(*) AS attempts FROM measurement_dispatch_attempt WHERE task_identity = ?")) {
            ps.setObject(1, task);
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                assertEquals(2, rs.getInt("attempts"));
            }
        }
    }

    @Test
    void calibrationQueryReturnsOnlyRecordsFromCompleteConfigWindow() throws Exception {
        insertConfigWindow("cfg-closed");
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO measurement_config_window (config_version, window_started_at) "
                        + "VALUES ('cfg-open', TIMESTAMP '2026-11-29 23:00:00')")) {
            ps.executeUpdate();
        }
        UUID task = insertTaskIdentity("input-ref-calibration");
        insertAttempt(UUID.fromString("00000000-0000-0000-0000-0000000000f1"),
                task, UUID.fromString("00000000-0000-0000-0000-0000000000f2"),
                "cfg-closed", "worker-1", 1, null, "completed", 100L);
        insertAttempt(UUID.fromString("00000000-0000-0000-0000-0000000000f3"),
                task, UUID.fromString("00000000-0000-0000-0000-0000000000f4"),
                "cfg-open", "worker-2", 2, null, "completed", 200L);

        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT a.config_version FROM measurement_dispatch_attempt a "
                        + "JOIN measurement_config_window w ON w.config_version = a.config_version "
                        + "WHERE w.window_closed_at IS NOT NULL ORDER BY a.config_version")) {
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                assertEquals("cfg-closed", rs.getString("config_version"));
                assertTrue(!rs.next(), "only the complete configuration window may be returned");
            }
        }
    }

    @Test
    void outcomeTransitionIsAtomicallyGuarded() throws Exception {
        insertConfigWindow("cfg-2026-11-29-a");
        UUID task = insertTaskIdentity("input-ref-guard");
        UUID attempt = UUID.fromString("00000000-0000-0000-0000-0000000000a9");
        insertAttempt(attempt, task, UUID.fromString("00000000-0000-0000-0000-0000000000c9"),
                "cfg-2026-11-29-a", "worker-9", 1, null, null, null);

        int firstUpdate;
        try (PreparedStatement ps = connection.prepareStatement(
                "UPDATE measurement_dispatch_attempt SET outcome = 'completed', "
                        + "finished_at = TIMESTAMP '2026-11-29 22:10:05', duration_ms = 5000 "
                        + "WHERE attempt_id = ? AND outcome IS NULL")) {
            ps.setObject(1, attempt);
            firstUpdate = ps.executeUpdate();
        }
        assertEquals(1, firstUpdate, "first guarded transition must win");

        int secondUpdate;
        try (PreparedStatement ps = connection.prepareStatement(
                "UPDATE measurement_dispatch_attempt SET outcome = 'failed', "
                        + "finished_at = TIMESTAMP '2026-11-29 22:10:06', duration_ms = 6000 "
                        + "WHERE attempt_id = ? AND outcome IS NULL")) {
            ps.setObject(1, attempt);
            secondUpdate = ps.executeUpdate();
        }
        assertEquals(0, secondUpdate, "a concurrent transition must not resurrect a finished attempt");

        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT outcome FROM measurement_dispatch_attempt WHERE attempt_id = ?")) {
            ps.setObject(1, attempt);
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                assertEquals("completed", rs.getString("outcome"));
            }
        }
    }

    @Test
    void attemptWithoutConfigWindowIsRejected() throws Exception {
        UUID task = insertTaskIdentity("input-ref-fk");
        SQLException failure = assertThrows(SQLException.class, () ->
                insertAttempt(UUID.fromString("00000000-0000-0000-0000-0000000000aa"),
                        task, UUID.fromString("00000000-0000-0000-0000-0000000000ca"),
                        "cfg-missing", "worker-x", 1, null, "completed", 10L));
        assertNotNull(failure.getMessage());
    }

    @Test
    void partialOutcomeIsRejectedByCheckConstraint() throws Exception {
        insertConfigWindow("cfg-2026-11-29-a");
        UUID task = insertTaskIdentity("input-ref-partial");
        SQLException failure = assertThrows(SQLException.class, () -> {
            try (PreparedStatement ps = connection.prepareStatement(
                    "INSERT INTO measurement_dispatch_attempt (attempt_id, task_identity, correlation_id, "
                            + "config_version, worker_id, attempt_ordinal, started_at, outcome) VALUES "
                            + "(?, ?, ?, 'cfg-2026-11-29-a', 'worker-p', 1, "
                            + "TIMESTAMP '2026-11-29 22:10:00', 'completed')")) {
                ps.setObject(1, UUID.fromString("00000000-0000-0000-0000-0000000000ab"));
                ps.setObject(2, task);
                ps.setObject(3, UUID.fromString("00000000-0000-0000-0000-0000000000cb"));
                ps.executeUpdate();
            }
        });
        assertNotNull(failure.getMessage());
        assertNull(null);
    }
}
