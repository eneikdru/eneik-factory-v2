package com.eneik.factory.retrieval;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.eneik.factory.retrieval.RetrievalTelemetryRepository.RunRecord;
import com.eneik.factory.retrieval.RetrievalTelemetryRepository.RunStatus;
import com.eneik.factory.retrieval.RetrievalTelemetryRepository.Selection;
import com.eneik.factory.retrieval.RetrievalTelemetryRepository.TieBreak;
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

class RetrievalTelemetryRepositoryTest {

    private static final Instant FIXED_NOW = Instant.parse("2026-01-01T00:00:00Z");

    private Connection connection;
    private RetrievalTelemetryRepository repository;

    @BeforeEach
    void setUp() throws Exception {
        connection = DriverManager.getConnection("jdbc:h2:mem:retrieval;DB_CLOSE_DELAY=-1", "sa", "");
        try (Statement ddl = connection.createStatement()) {
            ddl.execute("CREATE TABLE retrieval_run ("
                    + "run_id VARCHAR(64) NOT NULL PRIMARY KEY, "
                    + "query_hash CHAR(64) NOT NULL, "
                    + "status VARCHAR(16) NOT NULL, "
                    + "failed_slot_id VARCHAR(32) NULL, "
                    + "created_at TIMESTAMP NOT NULL)");
            ddl.execute("CREATE TABLE retrieval_selection ("
                    + "selection_id BIGINT AUTO_INCREMENT PRIMARY KEY, "
                    + "run_id VARCHAR(64) NOT NULL, "
                    + "slot_id VARCHAR(32) NOT NULL, "
                    + "effective_weight NUMERIC(6,3) NOT NULL, "
                    + "tie_break VARCHAR(32) NOT NULL, "
                    + "selection_rank INTEGER NOT NULL, "
                    + "CONSTRAINT fk_sel_run FOREIGN KEY (run_id) REFERENCES retrieval_run (run_id) "
                    + "ON DELETE CASCADE)");
        }
        repository = new RetrievalTelemetryRepository(connection);
    }

    @AfterEach
    void tearDown() throws Exception {
        try (Statement ddl = connection.createStatement()) {
            ddl.execute("DROP TABLE retrieval_selection");
            ddl.execute("DROP TABLE retrieval_run");
        }
        connection.close();
    }

    @Test
    void storesSelectedSlotsWithWeightsAndTieBreak() throws Exception {
        RunRecord run = new RunRecord("run-1", "a".repeat(64), RunStatus.COMPLETED, null, FIXED_NOW);
        repository.saveRun(run, List.of(
                new Selection("SLOT-03", new BigDecimal("5.000"), TieBreak.WEIGHT, 0),
                new Selection("SLOT-07", new BigDecimal("2.500"), TieBreak.NONE, 1)));

        List<Selection> stored = repository.findSelectionsByRunId("run-1");
        assertEquals(2, stored.size());
        assertEquals("SLOT-03", stored.get(0).slotId());
        assertEquals(0, new BigDecimal("5.000").compareTo(stored.get(0).effectiveWeight()));
        assertEquals(TieBreak.WEIGHT, stored.get(0).tieBreak());
    }

    @Test
    void returnsSelectionsInWeightOrder() throws Exception {
        RunRecord run = new RunRecord("run-2", "b".repeat(64), RunStatus.COMPLETED, null, FIXED_NOW);
        repository.saveRun(run, List.of(
                new Selection("SLOT-01", new BigDecimal("1.000"), TieBreak.NONE, 0),
                new Selection("SLOT-09", new BigDecimal("8.000"), TieBreak.RECENCY, 1),
                new Selection("SLOT-04", new BigDecimal("4.000"), TieBreak.SLOT_ID, 2)));

        List<Selection> stored = repository.findSelectionsByRunId("run-2");
        assertEquals("SLOT-09", stored.get(0).slotId());
        assertEquals("SLOT-04", stored.get(1).slotId());
        assertEquals("SLOT-01", stored.get(2).slotId());
    }

    @Test
    void degradedRunRecordsFailedSlot() throws Exception {
        RunRecord run = new RunRecord("run-3", "c".repeat(64), RunStatus.DEGRADED, "SLOT-11", FIXED_NOW);
        repository.saveRun(run, List.of(
                new Selection("SLOT-02", new BigDecimal("2.500"), TieBreak.NONE, 0)));

        try (Statement query = connection.createStatement();
             ResultSet rows = query.executeQuery(
                     "SELECT status, failed_slot_id FROM retrieval_run WHERE run_id = 'run-3'")) {
            assertTrue(rows.next());
            assertEquals("DEGRADED", rows.getString("status"));
            assertEquals("SLOT-11", rows.getString("failed_slot_id"));
        }
    }

    @Test
    void degradedRunWithoutFailedSlotIsRejected() {
        assertThrows(IllegalArgumentException.class,
                () -> new RunRecord("run-4", "d".repeat(64), RunStatus.DEGRADED, null, FIXED_NOW));
    }

    @Test
    void purgeRemovesOldRunsAndTheirSelectionsOnly() throws Exception {
        RunRecord oldRun = new RunRecord("run-old", "e".repeat(64), RunStatus.COMPLETED, null,
                Instant.parse("2025-01-01T00:00:00Z"));
        RunRecord newRun = new RunRecord("run-new", "f".repeat(64), RunStatus.COMPLETED, null,
                Instant.parse("2026-06-01T00:00:00Z"));
        repository.saveRun(oldRun, List.of(
                new Selection("SLOT-05", new BigDecimal("5.000"), TieBreak.NONE, 0)));
        repository.saveRun(newRun, List.of(
                new Selection("SLOT-06", new BigDecimal("5.000"), TieBreak.NONE, 0)));

        int purged = repository.purgeRunsOlderThan(Instant.parse("2026-01-01T00:00:00Z"));

        assertEquals(1, purged);
        assertTrue(repository.findSelectionsByRunId("run-old").isEmpty());
        assertEquals(1, repository.findSelectionsByRunId("run-new").size());
    }
}
