package com.eneik.factory.retrieval;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Focused verification of the retrieval audit schema and its repository contract.
 *
 * <p>Runs against an in-memory H2 database in PostgreSQL compatibility mode so the
 * migration file itself is exercised, not a hand-written copy of it.
 */
class RetrievalAuditSchemaTest {

    private static final String MIGRATION =
            "src/main/resources/db/migration/V20261129223429786__create_retrieval_audit_schema.sql";

    private Connection connection;
    private DataSource dataSource;
    private RetrievalTelemetryRepository repository;

    @BeforeEach
    void setUp() throws Exception {
        connection = DriverManager.getConnection(
                "jdbc:h2:mem:retrieval_audit;MODE=PostgreSQL;DB_CLOSE_DELAY=-1", "sa", "");
        applyMigration();
        dataSource = new SingleConnectionDataSource(connection);
        repository = new RetrievalTelemetryRepository(dataSource);
    }

    @AfterEach
    void tearDown() throws Exception {
        try (Statement statement = connection.createStatement()) {
            statement.execute("DROP ALL OBJECTS");
        }
        connection.close();
    }

    private void applyMigration() throws Exception {
        String sql = new String(java.nio.file.Files.readAllBytes(java.nio.file.Path.of(MIGRATION)),
                java.nio.charset.StandardCharsets.UTF_8);
        try (Statement statement = connection.createStatement()) {
            for (String raw : sql.split(";")) {
                String trimmed = raw.trim();
                if (trimmed.isEmpty() || trimmed.startsWith("--")) {
                    continue;
                }
                statement.execute(trimmed);
            }
        }
    }

    @Test
    void storesSelectedSlotsWithWeightsAndTieBreak() {
        long runId = repository.recordRun("run-1", "LOWEST_SLOT_ID", List.of(
                RetrievalSelection.selected("SLOT-03", 5.0d),
                RetrievalSelection.selected("SLOT-07", 2.5d)));

        assertTrue(runId > 0);
        List<RetrievalSelection> stored = repository.findSelectionsByRunId(runId);
        assertEquals(2, stored.size());
        assertEquals("SLOT-03", stored.get(0).slotId());
        assertEquals("SLOT-07", stored.get(1).slotId());
        assertEquals("LOWEST_SLOT_ID", readTieBreak(runId));
    }

    @Test
    void selectionsAreReturnedInWeightOrder() {
        long runId = repository.recordRun("run-order", "LOWEST_SLOT_ID", List.of(
                RetrievalSelection.selected("SLOT-01", 1.0d),
                RetrievalSelection.selected("SLOT-09", 8.0d),
                RetrievalSelection.selected("SLOT-04", 4.0d)));

        List<RetrievalSelection> stored = repository.findSelectionsByRunId(runId);
        assertEquals(List.of("SLOT-09", "SLOT-04", "SLOT-01"),
                stored.stream().map(RetrievalSelection::slotId).toList());
    }

    @Test
    void failedSlotLoadMarksRunDegradedNotFailed() {
        long runId = repository.recordDegradedRun("run-degraded", "LOWEST_SLOT_ID",
                List.of(RetrievalSelection.selected("SLOT-02", 5.0d)),
                "SLOT-11", "slot file missing");

        assertEquals("DEGRADED", readStatus(runId));
        assertTrue(readDegradedReason(runId).contains("SLOT-11"));

        List<RetrievalSelection> stored = repository.findSelectionsByRunId(runId);
        RetrievalSelection failed = stored.stream()
                .filter(s -> !s.selected())
                .findFirst()
                .orElseThrow();
        assertEquals("SLOT-11", failed.slotId());
        assertEquals("slot file missing", failed.failureReason());
    }

    @Test
    void purgeRemovesOldRunsAndCascadesSelections() throws Exception {
        long oldRun = repository.recordRun("run-old", "LOWEST_SLOT_ID",
                List.of(RetrievalSelection.selected("SLOT-05", 5.0d)));
        long newRun = repository.recordRun("run-new", "LOWEST_SLOT_ID",
                List.of(RetrievalSelection.selected("SLOT-06", 5.0d)));

        try (var statement = connection.prepareStatement(
                "UPDATE retrieval_run SET created_at = ? WHERE id = ?")) {
            statement.setTimestamp(1, java.sql.Timestamp.from(Instant.now().minus(Duration.ofDays(90))));
            statement.setLong(2, oldRun);
            statement.executeUpdate();
        }

        int purged = repository.purgeOlderThan(Duration.ofDays(30), Instant.now());
        assertEquals(1, purged);
        assertTrue(repository.findSelectionsByRunId(oldRun).isEmpty());
        assertFalse(repository.findSelectionsByRunId(newRun).isEmpty());
    }

    @Test
    void duplicateRunKeyIsRejected() {
        repository.recordRun("run-dup", "LOWEST_SLOT_ID",
                List.of(RetrievalSelection.selected("SLOT-01", 1.0d)));
        assertThrows(RetrievalTelemetryException.class, () -> repository.recordRun(
                "run-dup", "LOWEST_SLOT_ID",
                List.of(RetrievalSelection.selected("SLOT-02", 2.5d))));
    }

    private String readStatus(long runId) {
        return readString("SELECT status FROM retrieval_run WHERE id = " + runId);
    }

    private String readTieBreak(long runId) {
        return readString("SELECT tie_break FROM retrieval_run WHERE id = " + runId);
    }

    private String readDegradedReason(long runId) {
        return readString("SELECT degraded_reason FROM retrieval_run WHERE id = " + runId);
    }

    private String readString(String sql) {
        try (Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery(sql)) {
            assertTrue(resultSet.next(), "expected a row for: " + sql);
            String value = resultSet.getString(1);
            assertNotNull(value, "expected a non-null value for: " + sql);
            return value;
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Minimal DataSource adapter over a single shared in-memory connection. */
    private static final class SingleConnectionDataSource implements DataSource {
        private final Connection connection;

        private SingleConnectionDataSource(Connection connection) {
            this.connection = connection;
        }

        @Override
        public Connection getConnection() {
            return connection;
        }

        @Override
        public Connection getConnection(String username, String password) {
            return connection;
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
        public <T> T unwrap(Class<T> iface) throws SQLException {
            if (iface.isInstance(this)) {
                return iface.cast(this);
            }
            throw new SQLException("not a wrapper for " + iface);
        }

        @Override
        public boolean isWrapperFor(Class<?> iface) {
            return iface.isInstance(this);
        }
    }
}
