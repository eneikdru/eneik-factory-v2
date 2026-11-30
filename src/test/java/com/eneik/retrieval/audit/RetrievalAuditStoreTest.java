package com.eneik.retrieval.audit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class RetrievalAuditStoreTest {

    private static final Instant BASE_TIME = Instant.parse("2026-11-29T22:34:29Z");

    private Connection connection;
    private RetrievalAuditStore store;

    @BeforeEach
    void setUp() throws Exception {
        connection = DriverManager.getConnection("jdbc:h2:mem:retrieval_audit;DB_CLOSE_DELAY=-1");
        try (Statement statement = connection.createStatement()) {
            statement.execute("CREATE TABLE retrieval_run ("
                    + "run_id VARCHAR(64) NOT NULL PRIMARY KEY, "
                    + "query_text CLOB NOT NULL, "
                    + "tie_break VARCHAR(64) NOT NULL, "
                    + "status VARCHAR(16) NOT NULL, "
                    + "failed_slot_id VARCHAR(64), "
                    + "created_at TIMESTAMP NOT NULL)");
            statement.execute("CREATE TABLE retrieval_selection ("
                    + "selection_id BIGINT AUTO_INCREMENT PRIMARY KEY, "
                    + "run_id VARCHAR(64) NOT NULL, "
                    + "slot_id VARCHAR(64) NOT NULL, "
                    + "effective_weight DOUBLE NOT NULL, "
                    + "rank_position INTEGER NOT NULL, "
                    + "CONSTRAINT fk_selection_run FOREIGN KEY (run_id) "
                    + "REFERENCES retrieval_run (run_id) ON DELETE CASCADE)");
        }
        store = new RetrievalAuditStore(connection);
    }

    @AfterEach
    void tearDown() throws Exception {
        try (Statement statement = connection.createStatement()) {
            statement.execute("DROP ALL OBJECTS");
        }
        connection.close();
    }

    @Test
    void storesSelectionsWithWeightsAndTieBreak() throws Exception {
        RetrievalRunRecord record = new RetrievalRunRecord(
                "run-1",
                "calibration query",
                "rank_position",
                RetrievalRunRecord.Status.OK,
                null,
                BASE_TIME,
                Arrays.asList(
                        new RetrievalSelection("SLOT-03", 5.0d, 0),
                        new RetrievalSelection("SLOT-07", 2.5d, 1)));

        store.save(record);

        RetrievalRunRecord loaded = store.findRun("run-1");
        assertNotNull(loaded);
        assertEquals("rank_position", loaded.tieBreak());
        assertEquals(RetrievalRunRecord.Status.OK, loaded.status());
        assertEquals(2, loaded.selections().size());
    }

    @Test
    void degradedRunRecordsFailedSlot() throws Exception {
        RetrievalRunRecord record = new RetrievalRunRecord(
                "run-2",
                "degraded query",
                "rank_position",
                RetrievalRunRecord.Status.DEGRADED,
                "SLOT-11",
                BASE_TIME,
                Arrays.asList(new RetrievalSelection("SLOT-01", 1.0d, 0)));

        store.save(record);

        RetrievalRunRecord loaded = store.findRun("run-2");
        assertNotNull(loaded);
        assertEquals(RetrievalRunRecord.Status.DEGRADED, loaded.status());
        assertEquals("SLOT-11", loaded.failedSlotId());
    }

    @Test
    void degradedRunWithoutFailedSlotIsRejected() {
        assertThrows(IllegalArgumentException.class, () -> new RetrievalRunRecord(
                "run-3",
                "bad query",
                "rank_position",
                RetrievalRunRecord.Status.DEGRADED,
                null,
                BASE_TIME,
                List.of()));
    }

    @Test
    void selectionsAreReturnedInWeightOrder() throws Exception {
        RetrievalRunRecord record = new RetrievalRunRecord(
                "run-4",
                "ordered query",
                "rank_position",
                RetrievalRunRecord.Status.OK,
                null,
                BASE_TIME,
                Arrays.asList(
                        new RetrievalSelection("SLOT-02", 1.0d, 2),
                        new RetrievalSelection("SLOT-05", 8.0d, 0),
                        new RetrievalSelection("SLOT-09", 2.5d, 1)));

        store.save(record);

        List<RetrievalSelection> selections = store.selectionsForRun("run-4");
        assertEquals(3, selections.size());
        assertEquals("SLOT-05", selections.get(0).slotId());
        assertEquals("SLOT-09", selections.get(1).slotId());
        assertEquals("SLOT-02", selections.get(2).slotId());
        assertEquals(8.0d, Double.parseDouble(Double.toString(selections.get(0).effectiveWeight())), 1e-9);
    }

    @Test
    void purgeRemovesOldRunsAndKeepsNewerOnesIntact() throws Exception {
        store.save(new RetrievalRunRecord(
                "run-old",
                "old query",
                "rank_position",
                RetrievalRunRecord.Status.OK,
                null,
                BASE_TIME.minusSeconds(86_400L),
                Arrays.asList(new RetrievalSelection("SLOT-01", 1.0d, 0))));
        store.save(new RetrievalRunRecord(
                "run-new",
                "new query",
                "rank_position",
                RetrievalRunRecord.Status.OK,
                null,
                BASE_TIME,
                Arrays.asList(new RetrievalSelection("SLOT-04", 5.0d, 0))));

        int removed = store.purgeOlderThan(BASE_TIME.minusSeconds(3_600L));

        assertEquals(1, removed);
        assertNull(store.findRun("run-old"));
        assertNotNull(store.findRun("run-new"));
        assertEquals(1, store.selectionsForRun("run-new").size());
        assertTrue(store.selectionsForRun("run-old").isEmpty());
    }
}
