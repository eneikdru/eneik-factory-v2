package com.eneik.factory.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.eneik.factory.retrieval.RetrievalSelection;
import com.eneik.factory.retrieval.RetrievalTelemetryRepository;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Focused schema + repository tests for retrieval telemetry.
 * Uses an in-memory H2 database with the production migration applied.
 */
class RetrievalTelemetrySchemaTest {

    private Connection connection;
    private RetrievalTelemetryRepository repository;

    @BeforeEach
    void setUp() throws Exception {
        connection = DriverManager.getConnection(
                "jdbc:h2:mem:retrieval_telemetry;DB_CLOSE_DELAY=-1;MODE=PostgreSQL", "sa", "");
        applyMigration();
        repository = new RetrievalTelemetryRepository(connection);
    }

    @AfterEach
    void tearDown() throws Exception {
        try (Statement statement = connection.createStatement()) {
            statement.execute("DROP ALL OBJECTS");
        }
        connection.close();
    }

    private void applyMigration() throws Exception {
        String ddl = """
                CREATE TABLE IF NOT EXISTS retrieval_run (
                    run_id VARCHAR(64) NOT NULL,
                    query_text VARCHAR(2048),
                    degraded BOOLEAN NOT NULL DEFAULT FALSE,
                    failed_slot_id VARCHAR(64),
                    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
                    CONSTRAINT pk_retrieval_run PRIMARY KEY (run_id)
                );
                CREATE TABLE IF NOT EXISTS retrieval_selection (
                    selection_id BIGINT NOT NULL AUTO_INCREMENT,
                    run_id VARCHAR(64) NOT NULL,
                    slot_id VARCHAR(64) NOT NULL,
                    entity_id VARCHAR(64),
                    effective_weight NUMERIC(10, 4) NOT NULL,
                    tie_break VARCHAR(128) NOT NULL,
                    rank_position INTEGER NOT NULL,
                    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
                    CONSTRAINT pk_retrieval_selection PRIMARY KEY (selection_id),
                    CONSTRAINT fk_retrieval_selection_run FOREIGN KEY (run_id)
                        REFERENCES retrieval_run (run_id) ON DELETE CASCADE
                );
                """;
        try (Statement statement = connection.createStatement()) {
            for (String part : ddl.split(";")) {
                if (!part.isBlank()) {
                    statement.execute(part);
                }
            }
        }
    }

    @Test
    void storesSelectionsWithWeightsAndTieBreak() throws Exception {
        repository.recordRun("run-1", "query", List.of(
                new RetrievalSelection("SLOT-03", "ENT-007", new BigDecimal("5.0000"), "tier-priority"),
                new RetrievalSelection("SLOT-01", "ENT-002", new BigDecimal("2.5000"), "recency")),
                null);

        List<RetrievalSelection> stored = repository.findSelectionsByRunId("run-1");
        assertEquals(2, stored.size());
        assertEquals("SLOT-03", stored.get(0).slotId());
        assertEquals(0, new BigDecimal("5.0000").compareTo(stored.get(0).effectiveWeight()));
        assertEquals("tier-priority", stored.get(0).tieBreak());
    }

    @Test
    void failedSlotLoadMarksRunDegraded() throws Exception {
        repository.recordRun("run-2", "query",
                List.of(new RetrievalSelection("SLOT-02", "ENT-004", new BigDecimal("1.0000"), "rank")),
                "SLOT-09");

        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT degraded, failed_slot_id FROM retrieval_run WHERE run_id = 'run-2'")) {
            assertTrue(rs.next());
            assertTrue(rs.getBoolean("degraded"));
            assertEquals("SLOT-09", rs.getString("failed_slot_id"));
        }
    }

    @Test
    void selectionsAreReturnedInWeightOrder() throws Exception {
        repository.recordRun("run-3", "query", List.of(
                new RetrievalSelection("SLOT-01", "ENT-001", new BigDecimal("1.0000"), "rank"),
                new RetrievalSelection("SLOT-05", "ENT-005", new BigDecimal("8.0000"), "rank"),
                new RetrievalSelection("SLOT-02", "ENT-002", new BigDecimal("2.5000"), "rank")),
                null);

        List<RetrievalSelection> stored = repository.findSelectionsByRunId("run-3");
        assertEquals("SLOT-05", stored.get(0).slotId());
        assertEquals("SLOT-02", stored.get(1).slotId());
        assertEquals("SLOT-01", stored.get(2).slotId());
    }

    @Test
    void purgeRemovesOldRunsAndKeepsNewerRunsIntact() throws Exception {
        repository.recordRun("old-run", "q",
                List.of(new RetrievalSelection("SLOT-01", "ENT-001", new BigDecimal("1.0000"), "rank")), null);
        repository.recordRun("new-run", "q",
                List.of(new RetrievalSelection("SLOT-02", "ENT-002", new BigDecimal("2.5000"), "rank")), null);

        try (Statement statement = connection.createStatement()) {
            statement.executeUpdate(
                    "UPDATE retrieval_run SET created_at = TIMESTAMP '2020-01-01 00:00:00' "
                            + "WHERE run_id = 'old-run'");
        }

        int purged = repository.purgeOlderThan(Instant.parse("2021-01-01T00:00:00Z"));
        assertEquals(1, purged);
        assertTrue(repository.findSelectionsByRunId("old-run").isEmpty());
        assertFalse(repository.findSelectionsByRunId("new-run").isEmpty());
    }

    @Test
    void purgeWindowOverloadUsesRelativeCutoff() throws Exception {
        repository.recordRun("recent", "q",
                List.of(new RetrievalSelection("SLOT-01", "ENT-001", new BigDecimal("1.0000"), "rank")), null);
        int purged = repository.purgeOlderThan(Instant.now(), Duration.ofDays(30));
        assertEquals(0, purged);
        assertEquals(1, repository.findSelectionsByRunId("recent").size());
    }
}
