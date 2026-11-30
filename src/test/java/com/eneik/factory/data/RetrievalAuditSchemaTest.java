package com.eneik.factory.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.eneik.factory.retrieval.RetrievalSelection;
import com.eneik.factory.retrieval.RetrievalTelemetryException;
import com.eneik.factory.retrieval.RetrievalTelemetryRepository;
import com.eneik.factory.retrieval.RetrievalTelemetryRepository.RetrievalRunRecord;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class RetrievalAuditSchemaTest {

    private static final Instant START = Instant.parse("2026-11-29T22:00:00Z");
    private static final Instant END = Instant.parse("2026-11-29T22:00:05Z");

    private Connection connection;
    private RetrievalTelemetryRepository repository;

    @BeforeEach
    void setUp() throws Exception {
        connection = DriverManager.getConnection(
                "jdbc:h2:mem:retrieval_audit;DB_CLOSE_DELAY=-1;MODE=PostgreSQL", "sa", "");
        try (Statement statement = connection.createStatement()) {
            statement.execute("RUNSCRIPT FROM 'classpath:db/migration/"
                    + "V20261129223429786__create_retrieval_audit_schema.sql'");
        }
        repository = new RetrievalTelemetryRepository(connection);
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
        RetrievalRunRecord run = RetrievalRunRecord.completed("run-1", "query", START, END);
        repository.recordRun(run, List.of(
                selection("SLOT-03", "ENT-003", "T3", "5.000", "7.500", "higher-effective-weight"),
                selection("SLOT-01", "ENT-001", "T1", "1.000", "1.000", "stable-slot-order")));

        List<RetrievalSelection> stored = repository.selectionsForRun("run-1");
        assertEquals(2, stored.size());
        assertEquals("SLOT-03", stored.get(0).slotId());
        assertEquals(0, new BigDecimal("7.500").compareTo(stored.get(0).effectiveWeight()));
        assertEquals("higher-effective-weight", stored.get(0).tieBreak());
    }

    @Test
    void returnsSelectionsInWeightOrder() throws Exception {
        RetrievalRunRecord run = RetrievalRunRecord.completed("run-2", "query", START, END);
        repository.recordRun(run, List.of(
                selection("SLOT-01", "ENT-001", "T1", "1.000", "1.000", "stable-slot-order"),
                selection("SLOT-02", "ENT-002", "T2", "2.500", "3.000", "higher-effective-weight"),
                selection("SLOT-03", "ENT-003", "T3", "5.000", "6.000", "higher-effective-weight")));

        List<RetrievalSelection> stored = repository.selectionsForRun("run-2");
        assertEquals(List.of("SLOT-03", "SLOT-02", "SLOT-01"),
                stored.stream().map(RetrievalSelection::slotId).toList());
    }

    @Test
    void degradedRunRecordsFailedSlot() throws Exception {
        RetrievalRunRecord run = RetrievalRunRecord.degraded(
                "run-3", "query", "SLOT-07", START, END);
        repository.recordRun(run, List.of(
                selection("SLOT-01", "ENT-001", "T1", "1.000", "1.000", "stable-slot-order")));

        try (var statement = connection.prepareStatement(
                "SELECT status, failed_slot_id FROM retrieval_run WHERE run_id = ?")) {
            statement.setString(1, "run-3");
            try (var rs = statement.executeQuery()) {
                assertTrue(rs.next());
                assertEquals("DEGRADED", rs.getString("status"));
                assertEquals("SLOT-07", rs.getString("failed_slot_id"));
            }
        }
    }

    @Test
    void completedRunRejectsFailedSlot() {
        assertThrows(IllegalArgumentException.class,
                () -> new RetrievalRunRecord(
                        "run-4", "query", "COMPLETED", "SLOT-01", START, END));
    }

    @Test
    void purgeRemovesOldRunsAndTheirSelections() throws Exception {
        repository.recordRun(
                RetrievalRunRecord.completed("old", "query", START, END),
                List.of(selection("SLOT-01", "ENT-001", "T1", "1.000", "1.000", "stable-slot-order")));
        repository.recordRun(
                RetrievalRunRecord.completed("new", "query", END, END),
                List.of(selection("SLOT-02", "ENT-002", "T2", "2.500", "3.000", "higher-effective-weight")));

        int purged = repository.purgeRunsStartedBefore(END);
        assertEquals(1, purged);
        assertTrue(repository.selectionsForRun("old").isEmpty());
        assertEquals(1, repository.selectionsForRun("new").size());
    }

    @Test
    void duplicateSlotInSameRunIsRejected() throws Exception {
        RetrievalRunRecord run = RetrievalRunRecord.completed("run-5", "query", START, END);
        RetrievalSelection duplicate =
                selection("SLOT-01", "ENT-001", "T1", "1.000", "1.000", "stable-slot-order");
        assertThrows(RetrievalTelemetryException.class,
                () -> repository.recordRun(run, List.of(duplicate, duplicate)));
    }

    private static RetrievalSelection selection(
            String slotId,
            String entityId,
            String tier,
            String baseWeight,
            String effectiveWeight,
            String tieBreak) {
        return new RetrievalSelection(
                slotId,
                entityId,
                tier,
                new BigDecimal(baseWeight),
                new BigDecimal(effectiveWeight),
                tieBreak);
    }
}
