package com.eneik.retrieval.audit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.eneik.retrieval.audit.RetrievalAuditRepository.RunRecord;
import com.eneik.retrieval.audit.RetrievalAuditRepository.Selection;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class RetrievalAuditRepositoryTest {

    private Connection connection;
    private RetrievalAuditRepository repository;

    @BeforeEach
    void setUp() throws Exception {
        connection = DriverManager.getConnection("jdbc:h2:mem:retrieval_audit;DB_CLOSE_DELAY=-1");
        try (Statement ddl = connection.createStatement()) {
            ddl.execute("CREATE TABLE retrieval_run ("
                    + "run_id VARCHAR(64) NOT NULL PRIMARY KEY, "
                    + "query_hash VARCHAR(64) NOT NULL, "
                    + "status VARCHAR(16) NOT NULL DEFAULT 'COMPLETED', "
                    + "degraded BOOLEAN NOT NULL DEFAULT FALSE, "
                    + "failed_slot_id VARCHAR(32), "
                    + "created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP)");
            ddl.execute("CREATE TABLE retrieval_selection ("
                    + "selection_id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY, "
                    + "run_id VARCHAR(64) NOT NULL, "
                    + "slot_id VARCHAR(32) NOT NULL, "
                    + "effective_weight NUMERIC(10, 4) NOT NULL, "
                    + "tie_break VARCHAR(64) NOT NULL, "
                    + "rank_position INTEGER NOT NULL, "
                    + "created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP, "
                    + "CONSTRAINT fk_retrieval_selection_run FOREIGN KEY (run_id) "
                    + "REFERENCES retrieval_run (run_id) ON DELETE CASCADE)");
        }
        repository = new RetrievalAuditRepository(connection);
    }

    @AfterEach
    void tearDown() throws Exception {
        try (Statement drop = connection.createStatement()) {
            drop.execute("DROP ALL OBJECTS");
        }
        connection.close();
    }

    @Test
    void storesSelectedSlotIdsWithEffectiveWeightsAndTieBreak() throws Exception {
        repository.storeCompletedRun("run-1", "hash-1", List.of(
                new Selection("SLOT-03", new BigDecimal("5.0000"), "T3_BASE_WEIGHT", 1),
                new Selection("SLOT-07", new BigDecimal("2.5000"), "T2_BASE_WEIGHT", 2)));

        RunRecord stored = repository.findRun("run-1");
        assertNotNull(stored);
        assertEquals(RetrievalAuditRepository.STATUS_COMPLETED, stored.status());
        assertFalse(stored.degraded());
        assertNull(stored.failedSlotId());
        assertEquals(2, stored.selections().size());
        assertEquals("SLOT-03", stored.selections().get(0).slotId());
        assertEquals(0, new BigDecimal("5.0000").compareTo(stored.selections().get(0).effectiveWeight()));
        assertEquals("T3_BASE_WEIGHT", stored.selections().get(0).tieBreak());
    }

    @Test
    void failedSlotLoadMarksRunDegradedAndRecordsFailedSlotId() throws Exception {
        repository.storeDegradedRun("run-2", "hash-2", "SLOT-11", List.of(
                new Selection("SLOT-01", new BigDecimal("1.0000"), "T1_BASE_WEIGHT", 1)));

        RunRecord stored = repository.findRun("run-2");
        assertNotNull(stored);
        assertEquals(RetrievalAuditRepository.STATUS_DEGRADED, stored.status());
        assertTrue(stored.degraded());
        assertEquals("SLOT-11", stored.failedSlotId());
        assertEquals(1, stored.selections().size());
    }

    @Test
    void selectionsForRunAreReturnedInWeightOrder() throws Exception {
        repository.storeCompletedRun("run-3", "hash-3", List.of(
                new Selection("SLOT-01", new BigDecimal("1.0000"), "T1_BASE_WEIGHT", 1),
                new Selection("SLOT-05", new BigDecimal("8.0000"), "T3_CEILING", 2),
                new Selection("SLOT-02", new BigDecimal("4.0000"), "T2_CEILING", 3)));

        List<Selection> selections = repository.findSelectionsByRunId("run-3");
        assertEquals(3, selections.size());
        assertEquals("SLOT-05", selections.get(0).slotId());
        assertEquals("SLOT-02", selections.get(1).slotId());
        assertEquals("SLOT-01", selections.get(2).slotId());
    }

    @Test
    void purgeRemovesOldRunsWithoutBreakingNewerRuns() throws Exception {
        repository.storeCompletedRun("run-old", "hash-old", List.of(
                new Selection("SLOT-01", new BigDecimal("1.0000"), "T1_BASE_WEIGHT", 1)));
        repository.storeCompletedRun("run-new", "hash-new", List.of(
                new Selection("SLOT-02", new BigDecimal("2.5000"), "T2_BASE_WEIGHT", 1)));

        int purged = repository.purgeOlderThan(Instant.now().plusSeconds(60));
        assertEquals(2, purged);
        assertNull(repository.findRun("run-old"));
        assertNull(repository.findRun("run-new"));
        assertTrue(repository.findSelectionsByRunId("run-new").isEmpty());
    }

    @Test
    void statusTransitionIsAtomicallyGuarded() throws Exception {
        repository.storeCompletedRun("run-4", "hash-4", List.of(
                new Selection("SLOT-01", new BigDecimal("1.0000"), "T1_BASE_WEIGHT", 1)));

        assertTrue(repository.transitionStatus("run-4",
                RetrievalAuditRepository.STATUS_COMPLETED,
                RetrievalAuditRepository.STATUS_DEGRADED));
        assertFalse(repository.transitionStatus("run-4",
                RetrievalAuditRepository.STATUS_COMPLETED,
                RetrievalAuditRepository.STATUS_DEGRADED));
    }
}
