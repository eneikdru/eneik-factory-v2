package com.eneik.factory.retrieval;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.PrintWriter;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import java.util.logging.Logger;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Exercises the retrieval inspection read model against an in-memory H2 database
 * reached through a plain {@link DriverManager}-backed {@link DataSource}, so the
 * test does not depend on the optional {@code org.h2.jdbcx} package.
 */
class RetrievalInspectionServiceTest {

    private static final String URL =
            "jdbc:h2:mem:retrieval_inspection;DB_CLOSE_DELAY=-1;MODE=PostgreSQL";

    private DataSource dataSource;
    private RetrievalInspectionService service;

    @BeforeEach
    void setUp() throws SQLException {
        dataSource = new DriverManagerDataSource(URL);
        try (Connection connection = dataSource.getConnection();
             Statement statement = connection.createStatement()) {
            statement.execute("DROP TABLE IF EXISTS retrieval_selection");
            statement.execute("DROP TABLE IF EXISTS retrieval_run");
            statement.execute("CREATE TABLE retrieval_run ("
                    + "id BIGINT AUTO_INCREMENT PRIMARY KEY, "
                    + "run_key VARCHAR(255) NOT NULL, "
                    + "status VARCHAR(32) NOT NULL, "
                    + "tie_break VARCHAR(255), "
                    + "degraded_reason VARCHAR(255), "
                    + "created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP)");
            statement.execute("CREATE TABLE retrieval_selection ("
                    + "id BIGINT AUTO_INCREMENT PRIMARY KEY, "
                    + "run_id BIGINT NOT NULL, "
                    + "slot_id VARCHAR(64) NOT NULL, "
                    + "effective_weight DOUBLE PRECISION NOT NULL, "
                    + "selected BOOLEAN NOT NULL, "
                    + "failure_reason VARCHAR(255))");
        }
        service = new RetrievalInspectionService(dataSource);
    }

    @Test
    void returnsRankedSlotsWithWeightsAndTieBreak() {
        RetrievalTelemetryRepository repository = new RetrievalTelemetryRepository(dataSource);
        long runId = repository.recordRun(
                "run-alpha",
                "effective_weight DESC, slot_id ASC",
                List.of(
                        RetrievalSelection.selected("SLOT-03", 2.5d),
                        RetrievalSelection.selected("SLOT-01", 5.0d),
                        RetrievalSelection.selected("SLOT-02", 5.0d)));

        RetrievalRunView view = service.inspect(runId);

        assertEquals(runId, view.runId());
        assertEquals("run-alpha", view.runKey());
        assertEquals("effective_weight DESC, slot_id ASC", view.tieBreak());
        assertEquals(3, view.slots().size());
        assertEquals("SLOT-01", view.slots().get(0).slotId());
        assertEquals("SLOT-02", view.slots().get(1).slotId());
        assertEquals("SLOT-03", view.slots().get(2).slotId());
        assertEquals(5.0d, view.slots().get(0).effectiveWeight(), 1e-9);
        assertEquals(5.0d, view.slots().get(1).effectiveWeight(), 1e-9);
        assertEquals(2.5d, view.slots().get(2).effectiveWeight(), 1e-9);
    }

    @Test
    void unknownRunIdRaisesNotFound() {
        RetrievalRunNotFoundException error =
                assertThrows(RetrievalRunNotFoundException.class, () -> service.inspect(987654L));
        assertEquals(987654L, error.runId());
    }

    @Test
    void historyHonoursLimitAndSortsNewestFirst() throws SQLException {
        RetrievalTelemetryRepository repository = new RetrievalTelemetryRepository(dataSource);
        long first = repository.recordRun("run-1", "tie", List.of());
        long second = repository.recordRun("run-2", "tie", List.of());
        long third = repository.recordRun("run-3", "tie", List.of());
        try (Connection connection = dataSource.getConnection();
             Statement statement = connection.createStatement()) {
            statement.executeUpdate("UPDATE retrieval_run SET created_at = "
                    + "TIMESTAMP '2026-01-01 00:00:00' WHERE id = " + first);
            statement.executeUpdate("UPDATE retrieval_run SET created_at = "
                    + "TIMESTAMP '2026-01-02 00:00:00' WHERE id = " + second);
            statement.executeUpdate("UPDATE retrieval_run SET created_at = "
                    + "TIMESTAMP '2026-01-03 00:00:00' WHERE id = " + third);
        }

        List<RetrievalRunSummary> history = service.history(2);

        assertEquals(2, history.size());
        assertEquals(third, history.get(0).runId());
        assertEquals(second, history.get(1).runId());
    }

    @Test
    void historyLimitIsClampedToAtLeastOne() {
        RetrievalTelemetryRepository repository = new RetrievalTelemetryRepository(dataSource);
        repository.recordRun("run-only", "tie", List.of());

        List<RetrievalRunSummary> history = service.history(0);

        assertEquals(1, history.size());
        assertTrue(history.get(0).runId() > 0L);
    }

    /** Minimal {@link DataSource} over {@link DriverManager}; no extra dependency. */
    private static final class DriverManagerDataSource implements DataSource {

        private final String url;

        private DriverManagerDataSource(String url) {
            this.url = url;
        }

        @Override
        public Connection getConnection() throws SQLException {
            return DriverManager.getConnection(url, "sa", "");
        }

        @Override
        public Connection getConnection(String username, String password) throws SQLException {
            return DriverManager.getConnection(url, username, password);
        }

        @Override
        public PrintWriter getLogWriter() {
            return null;
        }

        @Override
        public void setLogWriter(PrintWriter out) {
        }

        @Override
        public void setLoginTimeout(int seconds) {
        }

        @Override
        public int getLoginTimeout() {
            return 0;
        }

        @Override
        public Logger getParentLogger() {
            return Logger.getLogger(Logger.GLOBAL_LOGGER_NAME);
        }

        @Override
        public <T> T unwrap(Class<T> iface) throws SQLException {
            if (iface.isInstance(this)) {
                return iface.cast(this);
            }
            throw new SQLException("not a wrapper for " + iface.getName());
        }

        @Override
        public boolean isWrapperFor(Class<?> iface) {
            return iface.isInstance(this);
        }
    }
}
