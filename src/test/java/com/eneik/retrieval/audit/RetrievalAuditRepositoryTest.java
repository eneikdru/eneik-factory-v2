package com.eneik.retrieval.audit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class RetrievalAuditRepositoryTest {

    private static final Instant FIXED_NOW = Instant.parse("2026-11-29T22:34:29Z");
    private static final Clock FIXED_CLOCK = Clock.fixed(FIXED_NOW, ZoneOffset.UTC);

    private Connection connection;
    private RetrievalAuditRepository repository;

    @BeforeEach
    void setUp() throws Exception {
        connection = DriverManager.getConnection("jdbc:h2:mem:audit;DB_CLOSE_DELAY=-1");
        try (Statement st = connection.createStatement()) {
            st.execute("CREATE TABLE retrieval_run ("
                    + "run_id VARCHAR(64) PRIMARY KEY, "
                    + "query_text CLOB NOT NULL, "
                    + "status VARCHAR(16) NOT NULL, "
                    + "degraded BOOLEAN NOT NULL DEFAULT FALSE, "
                    + "failed_slot_id VARCHAR(64), "
                    + "tie_break VARCHAR(64), "
                    + "started_at TIMESTAMP NOT NULL, "
                    + "completed_at TIMESTAMP)");
            st.execute("CREATE TABLE retrieval_selection ("
                    + "selection_id BIGINT PRIMARY KEY, "
                    + "run_id VARCHAR(64) NOT NULL, "
                    + "slot_id VARCHAR(64) NOT NULL, "
                    + "effective_weight DOUBLE PRECISION NOT NULL, "
                    + "rank_position INTEGER NOT NULL, "
                    + "tie_break VARCHAR(64), "
                    + "created_at TIMESTAMP NOT NULL, "
                    + "CONSTRAINT fk_retrieval_selection_run FOREIGN KEY (run_id) "
                    + "REFERENCES retrieval_run (run_id) ON DELETE CASCADE)");
        }
        repository = new RetrievalAuditRepository(connection, FIXED_CLOCK);
    }

    @AfterEach
    void tearDown() throws Exception {
        try (Statement st = connection.createStatement()) {
            st.execute("DROP ALL OBJECTS");
        }
        connection.close();
    }

    @Test
    void storesSelectionsWithWeightsAndTieBreak() throws Exception {
        repository.startRun("run-1", "query");
        repository.recordSelection(1L, "run-1", "SLOT-03", 5.0, 1, "T3_OVER_T2");
        repository.recordSelection(2L, "run-1", "SLOT-07", 2.5, 2, "T3_OVER_T2");
        assertTrue(repository.finishRun("run-1", null, "T3_OVER_T2"));

        List<RetrievalAuditRepository.Selection> selections = repository.selectionsForRun("run-1");
        assertEquals(2, selections.size());
        assertEquals("SLOT-03", selections.get(0).slotId());
        assertEquals(5.0, selections.get(0).effectiveWeight(), 1e-9);
        assertEquals("T3_OVER_T2", selections.get(0).tieBreak());
        assertEquals("SLOT-07", selections.get(1).slotId());
        assertEquals(2.5, selections.get(1).effectiveWeight(), 1e-9);
    }

    @Test
    void failedSlotLoadMarksRunDegradedNotFailed() throws Exception {
        repository.startRun("run-2", "query");
        repository.recordSelection(3L, "run-2", "SLOT-01", 1.0, 1, "T1_FLOOR");
        assertTrue(repository.finishRun("run-2", "SLOT-09", "T1_FLOOR"));

        try (Statement st = connection.createStatement();
             var rs = st.executeQuery(
                     "SELECT status, degraded, failed_slot_id FROM retrieval_run WHERE run_id = 'run-2'")) {
            assertTrue(rs.next());
            assertEquals("DEGRADED", rs.getString("status"));
            assertTrue(rs.getBoolean("degraded"));
            assertEquals("SLOT-09", rs.getString("failed_slot_id"));
        }
    }

    @Test
    void selectionsAreReturnedInWeightOrder() throws Exception {
        repository.startRun("run-3", "query");
        repository.recordSelection(4L, "run-3", "SLOT-02", 1.0, 3, "T1_FLOOR");
        repository.recordSelection(5L, "run-3", "SLOT-05", 5.0, 1, "T3_OVER_T2");
        repository.recordSelection(6L, "run-3", "SLOT-08", 2.5, 2, "T3_OVER_T2");
        repository.finishRun("run-3", null, "T3_OVER_T2");

        List<RetrievalAuditRepository.Selection> selections = repository.selectionsForRun("run-3");
        assertEquals("SLOT-05", selections.get(0).slotId());
        assertEquals("SLOT-08", selections.get(1).slotId());
        assertEquals("SLOT-02", selections.get(2).slotId());
    }

    @Test
    void finishRunIsAtomicallyGuardedAgainstDoubleFinalization() throws Exception {
        repository.startRun("run-4", "query");
        assertTrue(repository.finishRun("run-4", null, "T3_OVER_T2"));
        assertFalse(repository.finishRun("run-4", "SLOT-11", "T3_OVER_T2"));
    }

    @Test
    void purgeRemovesOldRunsAndKeepsNewerRunsIntact() throws Exception {
        repository.startRun("old-run", "query");
        repository.recordSelection(7L, "old-run", "SLOT-04", 5.0, 1, "T3_OVER_T2");
        repository.finishRun("old-run", null, "T3_OVER_T2");

        try (var ps = connection.prepareStatement(
                "UPDATE retrieval_run SET started_at = ? WHERE run_id = 'old-run'")) {
            ps.setTimestamp(1, java.sql.Timestamp.from(FIXED_NOW.minus(Duration.ofDays(90))));
            ps.executeUpdate();
        }

        repository.startRun("new-run", "query");
        repository.recordSelection(8L, "new-run", "SLOT-06", 5.0, 1, "T3_OVER_T2");
        repository.finishRun("new-run", null, "T3_OVER_T2");

        int purged = repository.purgeOlderThan(Duration.ofDays(30));
        assertEquals(1, purged);
        assertTrue(repository.selectionsForRun("old-run").isEmpty());
        assertEquals(1, repository.selectionsForRun("new-run").size());
    }
    }
