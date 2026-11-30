package com.eneik.factory.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.eneik.factory.retrieval.RetrievalSelection;
import com.eneik.factory.retrieval.RetrievalTelemetryException;
import com.eneik.factory.retrieval.RetrievalTelemetryRepository;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class RetrievalAuditSchemaTest {

    private static final Instant RUN_AT = Instant.parse("2026-11-29T22:34:29Z");

    private Connection connection;
    private RetrievalTelemetryRepository repository;

    @BeforeEach
    void setUp() throws Exception {
        connection = DriverManager.getConnection("jdbc:h2:mem:retrieval_audit;DB_CLOSE_DELAY=-1");
        try (Statement statement = connection.createStatement()) {
            statement.execute("CREATE TABLE retrieval_run ("
                    + "run_id VARCHAR(64) PRIMARY KEY, query_text CLOB NOT NULL, "
                    + "status VARCHAR(16) NOT NULL, degraded_reason VARCHAR(255), "
                    + "created_at TIMESTAMP NOT NULL)");
            statement.execute("CREATE TABLE retrieval_selection ("
                    + "selection_id BIGINT AUTO_INCREMENT PRIMARY KEY, run_id VARCHAR(64) NOT NULL, "
                    + "slot_id VARCHAR(32) NOT NULL, entity_id VARCHAR(32) NOT NULL, "
                    + "effective_weight NUMERIC(6,3) NOT NULL, tier VARCHAR(8) NOT NULL, "
                    + "tie_break VARCHAR(64) NOT NULL, rank_position INTEGER NOT NULL, "
                    + "failed BOOLEAN NOT NULL DEFAULT FALSE, created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP, "
                    + "CONSTRAINT fk_retrieval_selection_run FOREIGN KEY (run_id) "
                    + "REFERENCES retrieval_run (run_id) ON DELETE CASCADE, "
                    + "CONSTRAINT uq_retrieval_selection_run_slot UNIQUE (run_id, slot_id))");
        }
        repository = new RetrievalTelemetryRepository(connection);
    }

    @AfterEach
    void tearDown() throws Exception {
        connection.close();
    }

    @Test
    void storesSelectionsWithWeightsAndTieBreak() {
        repository.recordRun("run-1", "query", List.of(
                selection("SLOT-00", "ENT-001", "5.000", "T3", "WEIGHT_THEN_SLOT_ID", 0),
                selection("SLOT-01", "ENT-002", "2.500", "T2", "WEIGHT_THEN_SLOT_ID", 1)),
                null, RUN_AT);

        List<RetrievalSelection> stored = repository.findByRunId("run-1");
        assertEquals(2, stored.size());
        assertEquals("SLOT-00", stored.get(0).slotId());
        assertEquals(0, new BigDecimal("5.000").compareTo(stored.get(0).effectiveWeight()));
        assertEquals("WEIGHT_THEN_SLOT_ID", stored.get(0).tieBreak());
    }

    @Test
    void failedSlotLoadMarksRunDegraded() throws Exception {
        repository.recordRun("run-2", "query",
                List.of(selection("SLOT-02", "ENT-003", "1.000", "T1", "WEIGHT_THEN_SLOT_ID", 0)),
                "SLOT-07", RUN_AT);

        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT status, degraded_reason FROM retrieval_run WHERE run_id = 'run-2'")) {
            assertTrue(rs.next());
            assertEquals("DEGRADED", rs.getString("status"));
            assertTrue(rs.getString("degraded_reason").contains("SLOT-07"));
        }
    }

    @Test
    void returnsSelectionsInWeightOrder() {
        repository.recordRun("run-3", "query", List.of(
                selection("SLOT-03", "ENT-004", "1.000", "T1", "WEIGHT_THEN_SLOT_ID", 0),
                selection("SLOT-04", "ENT-005", "8.000", "T3", "WEIGHT_THEN_SLOT_ID", 1),
                selection("SLOT-05", "ENT-006", "4.000", "T2", "WEIGHT_THEN_SLOT_ID", 2)),
                null, RUN_AT);

        List<RetrievalSelection> stored = repository.findByRunId("run-3");
        assertEquals("SLOT-04", stored.get(0).slotId());
        assertEquals("SLOT-05", stored.get(1).slotId());
        assertEquals("SLOT-03", stored.get(2).slotId());
    }

    @Test
    void purgeRemovesOldRunsAndTheirSelectionsOnly() throws Exception {
        repository.recordRun("old-run", "query",
                List.of(selection("SLOT-06", "ENT-007", "5.000", "T3", "WEIGHT_THEN_SLOT_ID", 0)),
                null, Instant.parse("2026-01-01T00:00:00Z"));
        repository.recordRun("new-run", "query",
                List.of(selection("SLOT-08", "ENT-008", "5.000", "T3", "WEIGHT_THEN_SLOT_ID", 0)),
                null, RUN_AT);

        int purged = repository.purgeOlderThan(Instant.parse("2026-06-01T00:00:00Z"));

        assertEquals(1, purged);
        assertTrue(repository.findByRunId("old-run").isEmpty());
        assertEquals(1, repository.findByRunId("new-run").size());
    }

    @Test
    void rejectsNegativeWeight() {
        assertThrows(IllegalArgumentException.class,
                () -> selection("SLOT-09", "ENT-009", "-1.000", "T1", "WEIGHT_THEN_SLOT_ID", 0));
    }

    @Test
    void duplicateSlotInSameRunIsRejected() {
        repository.recordRun("run-4", "query",
                List.of(selection("SLOT-10", "ENT-010", "5.000", "T3", "WEIGHT_THEN_SLOT_ID", 0)),
                null, RUN_AT);

        assertThrows(RetrievalTelemetryException.class, () -> repository.recordRun(
                "run-4", "query",
                List.of(selection("SLOT-10", "ENT-010", "5.000", "T3", "WEIGHT_THEN_SLOT_ID", 0)),
                null, RUN_AT));
    }

    private static RetrievalSelection selection(
            String slotId, String entityId, String weight, String tier, String tieBreak, int rank) {
        return new RetrievalSelection(
                slotId, entityId, new BigDecimal(weight), tier, tieBreak, rank, false);
    }
}
