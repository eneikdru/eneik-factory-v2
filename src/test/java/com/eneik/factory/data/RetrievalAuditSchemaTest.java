package com.eneik.factory.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.eneik.factory.retrieval.RetrievalSelection;
import com.eneik.factory.retrieval.RetrievalTelemetryRepository;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class RetrievalAuditSchemaTest {

    private Connection connection;
    private RetrievalTelemetryRepository repository;

    @BeforeEach
    void setUp() throws SQLException {
        connection = DriverManager.getConnection("jdbc:h2:mem:retrieval_audit;DB_CLOSE_DELAY=-1");
        try (Statement statement = connection.createStatement()) {
            statement.execute("CREATE TABLE retrieval_run ("
                    + "run_id VARCHAR(64) PRIMARY KEY, "
                    + "query_text TEXT NOT NULL, "
                    + "tie_break VARCHAR(64) NOT NULL, "
                    + "degraded BOOLEAN NOT NULL DEFAULT FALSE, "
                    + "failed_slot_id VARCHAR(32), "
                    + "created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP, "
                    + "CONSTRAINT retrieval_run_failed_slot_consistency CHECK ("
                    + "(degraded = FALSE AND failed_slot_id IS NULL) OR "
                    + "(degraded = TRUE AND failed_slot_id IS NOT NULL)))");
            statement.execute("CREATE TABLE retrieval_selection ("
                    + "run_id VARCHAR(64) NOT NULL, "
                    + "slot_id VARCHAR(32) NOT NULL, "
                    + "entity_id VARCHAR(32) NOT NULL, "
                    + "effective_weight NUMERIC(10,4) NOT NULL, "
                    + "rank INTEGER NOT NULL, "
                    + "created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP, "
                    + "CONSTRAINT retrieval_selection_pk PRIMARY KEY (run_id, slot_id), "
                    + "CONSTRAINT retrieval_selection_run_fk FOREIGN KEY (run_id) "
                    + "REFERENCES retrieval_run (run_id) ON DELETE CASCADE, "
                    + "CONSTRAINT retrieval_selection_weight_non_negative CHECK (effective_weight >= 0), "
                    + "CONSTRAINT retrieval_selection_rank_positive CHECK (rank > 0))");
        }
        repository = new RetrievalTelemetryRepository(connection);
    }

    @AfterEach
    void tearDown() throws SQLException {
        connection.close();
    }

    @Test
    void storesSelectionsWithWeightsAndTieBreak() throws SQLException {
        repository.recordRun("run-1", "query", "weight-desc-slot-asc", List.of(
                new RetrievalSelection("SLOT-03", "ENT-003", new BigDecimal("2.5000")),
                new RetrievalSelection("SLOT-01", "ENT-001", new BigDecimal("5.0000"))), null);

        List<RetrievalSelection> stored = repository.findByRunId("run-1");
        assertEquals(2, stored.size());
        assertEquals("SLOT-01", stored.get(0).slotId());
        assertEquals(0, new BigDecimal("5.0000").compareTo(stored.get(0).effectiveWeight()));
        assertEquals("SLOT-03", stored.get(1).slotId());

        try (Statement statement = connection.createStatement();
             ResultSet rows = statement.executeQuery(
                     "SELECT tie_break, degraded FROM retrieval_run WHERE run_id = 'run-1'")) {
            assertTrue(rows.next());
            assertEquals("weight-desc-slot-asc", rows.getString("tie_break"));
            assertFalse(rows.getBoolean("degraded"));
        }
    }

    @Test
    void failedSlotMarksRunDegradedRatherThanFailed() throws SQLException {
        repository.recordRun("run-2", "query", "weight-desc-slot-asc",
                List.of(new RetrievalSelection("SLOT-01", "ENT-001", new BigDecimal("5.0000"))),
                "SLOT-07");

        try (Statement statement = connection.createStatement();
             ResultSet rows = statement.executeQuery(
                     "SELECT degraded, failed_slot_id FROM retrieval_run WHERE run_id = 'run-2'")) {
            assertTrue(rows.next());
            assertTrue(rows.getBoolean("degraded"));
            assertEquals("SLOT-07", rows.getString("failed_slot_id"));
        }
        assertEquals(1, repository.findByRunId("run-2").size());
    }

    @Test
    void recordingTheSameRunTwiceIsIdempotent() throws SQLException {
        List<RetrievalSelection> selections =
                List.of(new RetrievalSelection("SLOT-01", "ENT-001", new BigDecimal("5.0000")));
        repository.recordRun("run-3", "query", "weight-desc-slot-asc", selections, null);
        repository.recordRun("run-3", "query", "weight-desc-slot-asc", selections, null);

        assertEquals(1, repository.findByRunId("run-3").size());
    }

    @Test
    void purgeRemovesOldRunsAndCascadesSelections() throws SQLException {
        repository.recordRun("run-old", "query", "weight-desc-slot-asc",
                List.of(new RetrievalSelection("SLOT-01", "ENT-001", new BigDecimal("5.0000"))), null);
        repository.recordRun("run-new", "query", "weight-desc-slot-asc",
                List.of(new RetrievalSelection("SLOT-02", "ENT-002", new BigDecimal("2.5000"))), null);

        try (Statement statement = connection.createStatement()) {
            statement.executeUpdate(
                    "UPDATE retrieval_run SET created_at = TIMESTAMP '2020-01-01 00:00:00' "
                            + "WHERE run_id = 'run-old'");
        }

        int purged = repository.purgeOlderThan(Instant.parse("2021-01-01T00:00:00Z"));
        assertEquals(1, purged);
        assertTrue(repository.findByRunId("run-old").isEmpty());
        assertEquals(1, repository.findByRunId("run-new").size());
    }

    @Test
    void negativeWeightIsRejectedBeforeItReachesStorage() {
        assertThrows(IllegalArgumentException.class,
                () -> new RetrievalSelection("SLOT-01", "ENT-001", new BigDecimal("-1.0000")));
    }
}
