package com.eneik.factory.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.eneik.factory.retrieval.RetrievalDecisionRepository;
import com.eneik.factory.retrieval.RetrievalDecisionRepository.RetrievalRunRecord;
import com.eneik.factory.retrieval.RetrievalDecisionRepository.RetrievalSelectionRecord;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Focused schema + repository tests for the retrieval decision audit slice.
 * Runs against an in-memory H2 database in PostgreSQL compatibility mode.
 */
class RetrievalDecisionSchemaTest {

    private Connection connection;
    private RetrievalDecisionRepository repository;

    @BeforeEach
    void setUp() throws SQLException {
        connection = DriverManager.getConnection(
                "jdbc:h2:mem:retrieval_audit;MODE=PostgreSQL;DB_CLOSE_DELAY=-1", "sa", "");
        try (Statement st = connection.createStatement()) {
            st.execute("CREATE TABLE retrieval_run ("
                    + "run_id VARCHAR(64) PRIMARY KEY, "
                    + "query_text TEXT NOT NULL, "
                    + "tie_break VARCHAR(64) NOT NULL, "
                    + "status VARCHAR(16) NOT NULL, "
                    + "failed_slot_id VARCHAR(64), "
                    + "created_at TIMESTAMP NOT NULL DEFAULT now(), "
                    + "CONSTRAINT ck_retrieval_run_status CHECK (status IN ('COMPLETED','DEGRADED')), "
                    + "CONSTRAINT ck_retrieval_run_degraded_has_failed_slot "
                    + "CHECK (status <> 'DEGRADED' OR failed_slot_id IS NOT NULL))");
            st.execute("CREATE TABLE retrieval_selection ("
                    + "selection_id BIGINT AUTO_INCREMENT PRIMARY KEY, "
                    + "run_id VARCHAR(64) NOT NULL, "
                    + "slot_id VARCHAR(64) NOT NULL, "
                    + "entity_id VARCHAR(64) NOT NULL, "
                    + "effective_weight NUMERIC(10,4) NOT NULL, "
                    + "rank_position INTEGER NOT NULL, "
                    + "created_at TIMESTAMP NOT NULL DEFAULT now(), "
                    + "CONSTRAINT fk_retrieval_selection_run FOREIGN KEY (run_id) "
                    + "REFERENCES retrieval_run (run_id) ON DELETE CASCADE, "
                    + "CONSTRAINT uq_retrieval_selection_run_slot UNIQUE (run_id, slot_id), "
                    + "CONSTRAINT ck_retrieval_selection_weight_non_negative CHECK (effective_weight >= 0), "
                    + "CONSTRAINT ck_retrieval_selection_rank_positive CHECK (rank_position > 0))");
        }
        repository = new RetrievalDecisionRepository(connection);
    }

    @AfterEach
    void tearDown() throws SQLException {
        try (Statement st = connection.createStatement()) {
            st.execute("DROP ALL OBJECTS");
        }
        connection.close();
    }

    @Test
    void storesSelectionsWithWeightsAndTieBreak() throws SQLException {
        RetrievalRunRecord run = new RetrievalRunRecord(
                "run-1", "query", "LOWEST_SLOT_ID", RetrievalRunRecord.STATUS_COMPLETED, null);
        repository.saveRun(run, List.of(
                new RetrievalSelectionRecord("SLOT-03", "ENT-003", new BigDecimal("5.0000")),
                new RetrievalSelectionRecord("SLOT-01", "ENT-001", new BigDecimal("8.0000"))));

        List<RetrievalSelectionRecord> stored = repository.findSelectionsByRunId("run-1");
        assertEquals(2, stored.size());
        assertEquals("SLOT-01", stored.get(0).slotId());
        assertEquals(0, new BigDecimal("8.0000").compareTo(stored.get(0).effectiveWeight()));
        assertEquals("SLOT-03", stored.get(1).slotId());
    }

    @Test
    void degradedRunRecordsFailedSlot() throws SQLException {
        RetrievalRunRecord run = new RetrievalRunRecord(
                "run-2", "query", "LOWEST_SLOT_ID", RetrievalRunRecord.STATUS_DEGRADED, "SLOT-07");
        repository.saveRun(run, List.of(
                new RetrievalSelectionRecord("SLOT-01", "ENT-001", new BigDecimal("5.0000"))));

        try (var ps = connection.prepareStatement(
                "SELECT status, failed_slot_id FROM retrieval_run WHERE run_id = ?")) {
            ps.setString(1, "run-2");
            try (var rs = ps.executeQuery()) {
                assertTrue(rs.next());
                assertEquals("DEGRADED", rs.getString("status"));
                assertEquals("SLOT-07", rs.getString("failed_slot_id"));
            }
        }
    }

    @Test
    void degradedRunWithoutFailedSlotIsRejected() {
        assertThrows(IllegalArgumentException.class, () -> new RetrievalRunRecord(
                "run-3", "query", "LOWEST_SLOT_ID", RetrievalRunRecord.STATUS_DEGRADED, null));
    }

    @Test
    void selectionsAreReturnedInWeightOrder() throws SQLException {
        RetrievalRunRecord run = new RetrievalRunRecord(
                "run-4", "query", "LOWEST_SLOT_ID", RetrievalRunRecord.STATUS_COMPLETED, null);
        repository.saveRun(run, List.of(
                new RetrievalSelectionRecord("SLOT-02", "ENT-002", new BigDecimal("2.5000")),
                new RetrievalSelectionRecord("SLOT-05", "ENT-005", new BigDecimal("5.0000")),
                new RetrievalSelectionRecord("SLOT-09", "ENT-009", new BigDecimal("1.0000"))));

        List<RetrievalSelectionRecord> stored = repository.findSelectionsByRunId("run-4");
        assertEquals("SLOT-05", stored.get(0).slotId());
        assertEquals("SLOT-02", stored.get(1).slotId());
        assertEquals("SLOT-09", stored.get(2).slotId());
    }

    @Test
    void purgeRemovesOldRunsAndCascadesSelections() throws SQLException {
        Instant now = Instant.parse("2026-11-29T22:00:00Z");
        RetrievalRunRecord oldRun = new RetrievalRunRecord(
                "run-old", "q", "LOWEST_SLOT_ID", RetrievalRunRecord.STATUS_COMPLETED, null);
        RetrievalRunRecord newRun = new RetrievalRunRecord(
                "run-new", "q", "LOWEST_SLOT_ID", RetrievalRunRecord.STATUS_COMPLETED, null);
        repository.saveRun(oldRun, List.of(
                new RetrievalSelectionRecord("SLOT-01", "ENT-001", new BigDecimal("5.0000"))));
        repository.saveRun(newRun, List.of(
                new RetrievalSelectionRecord("SLOT-02", "ENT-002", new BigDecimal("5.0000"))));

        try (var ps = connection.prepareStatement(
                "UPDATE retrieval_run SET created_at = ? WHERE run_id = ?")) {
            ps.setTimestamp(1, java.sql.Timestamp.from(now.minus(Duration.ofDays(30))));
            ps.setString(2, "run-old");
            ps.executeUpdate();
        }

        int purged = repository.purgeOlderThan(Duration.ofDays(7), now);
        assertEquals(1, purged);
        assertTrue(repository.findSelectionsByRunId("run-old").isEmpty());
        assertEquals(1, repository.findSelectionsByRunId("run-new").size());
    }
}
