package com.eneik.factory.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.eneik.factory.retrieval.RetrievalSelection;
import com.eneik.factory.retrieval.RetrievalTelemetryException;
import com.eneik.factory.retrieval.RetrievalTelemetryRepository;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Focused verification of the retrieval audit schema and repository.
 *
 * <p>Timestamps are fixed constants, never {@code Instant.now()}, so every
 * assertion is reproducible.
 */
class RetrievalAuditSchemaTest {

    private static final Instant RUN_AT = Instant.parse("2026-11-29T22:34:29Z");

    private Connection connection;
    private RetrievalTelemetryRepository repository;

    @BeforeEach
    void setUp() throws SQLException {
        connection = DriverManager.getConnection("jdbc:h2:mem:retrieval_audit;DB_CLOSE_DELAY=-1", "sa", "");
        try (Statement st = connection.createStatement()) {
            st.execute("RUNSCRIPT FROM 'classpath:db/migration/V20261129223429786__create_retrieval_audit_schema.sql'");
        }
        repository = new RetrievalTelemetryRepository(connection);
    }

    @AfterEach
    void tearDown() throws SQLException {
        try (Statement st = connection.createStatement()) {
            st.execute("DROP ALL OBJECTS");
        }
        connection.close();
    }

    @Test
    void storesSelectedSlotsWithWeightsAndTieBreak() {
        repository.recordRun("run-1", "query", List.of(
                new RetrievalSelection("SLOT-03", new BigDecimal("5.000"), "T3_BASE"),
                new RetrievalSelection("SLOT-07", new BigDecimal("2.500"), "T2_BASE")), RUN_AT);

        List<RetrievalSelection> stored = repository.findByRunId("run-1");

        assertEquals(2, stored.size());
        assertEquals("SLOT-03", stored.get(0).slotId());
        assertEquals(0, stored.get(0).effectiveWeight().compareTo(new BigDecimal("5.000")));
        assertEquals("T3_BASE", stored.get(0).tieBreak());
        assertEquals("SLOT-07", stored.get(1).slotId());
        assertEquals(0, stored.get(1).effectiveWeight().compareTo(new BigDecimal("2.500")));
    }

    @Test
    void returnsSelectionsInWeightOrderRegardlessOfInsertOrder() {
        repository.recordRun("run-2", "query", List.of(
                new RetrievalSelection("SLOT-01", new BigDecimal("1.000"), "T1_FLOOR"),
                new RetrievalSelection("SLOT-05", new BigDecimal("8.000"), "T3_CEILING"),
                new RetrievalSelection("SLOT-02", new BigDecimal("4.000"), "T2_CEILING")), RUN_AT);

        List<RetrievalSelection> stored = repository.findByRunId("run-2");

        assertEquals(List.of("SLOT-05", "SLOT-02", "SLOT-01"),
                stored.stream().map(RetrievalSelection::slotId).toList());
    }

    @Test
    void failedSlotLoadMarksRunDegradedInsteadOfFailing() throws SQLException {
        repository.recordRun("run-3", "query",
                List.of(new RetrievalSelection("SLOT-04", new BigDecimal("5.000"), "T3_BASE")), RUN_AT);

        assertTrue(repository.markDegraded("run-3", "SLOT-09"));

        try (Statement st = connection.createStatement();
             ResultSet rs = st.executeQuery(
                     "SELECT degraded, failed_slot_id FROM retrieval_run WHERE run_id = 'run-3'")) {
            assertTrue(rs.next());
            assertTrue(rs.getBoolean("degraded"));
            assertEquals("SLOT-09", rs.getString("failed_slot_id"));
        }
        assertEquals(1, repository.findByRunId("run-3").size());
    }

    @Test
    void markingDegradedTwiceIsAnIdempotentNoOp() {
        repository.recordRun("run-4", "query",
                List.of(new RetrievalSelection("SLOT-06", new BigDecimal("2.500"), "T2_BASE")), RUN_AT);

        assertTrue(repository.markDegraded("run-4", "SLOT-10"));
        assertFalse(repository.markDegraded("run-4", "SLOT-11"));
    }

    @Test
    void duplicateRunIdIsRejectedRatherThanDuplicatingAuditRows() {
        List<RetrievalSelection> selections =
                List.of(new RetrievalSelection("SLOT-08", new BigDecimal("1.000"), "T1_FLOOR"));
        repository.recordRun("run-5", "query", selections, RUN_AT);

        assertThrows(RetrievalTelemetryException.class,
                () -> repository.recordRun("run-5", "query", selections, RUN_AT));
        assertEquals(1, repository.findByRunId("run-5").size());
    }

    @Test
    void purgeRemovesOnlyRunsOutsideTheWindowAndKeepsNewerRunsIntact() throws SQLException {
        Instant old = RUN_AT.minus(Duration.ofDays(40));
        repository.recordRun("run-old", "query",
                List.of(new RetrievalSelection("SLOT-12", new BigDecimal("5.000"), "T3_BASE")), old);
        repository.recordRun("run-new", "query",
                List.of(new RetrievalSelection("SLOT-00", new BigDecimal("5.000"), "T3_BASE")), RUN_AT);

        int purged = repository.purgeOlderThan(RUN_AT, Duration.ofDays(30));

        assertEquals(1, purged);
        assertTrue(repository.findByRunId("run-old").isEmpty());
        assertEquals(1, repository.findByRunId("run-new").size());
        try (Statement st = connection.createStatement();
             ResultSet rs = st.executeQuery(
                     "SELECT COUNT(*) FROM retrieval_selection WHERE run_id = 'run-old'")) {
            assertTrue(rs.next());
            assertEquals(0, rs.getInt(1));
        }
    }
}
