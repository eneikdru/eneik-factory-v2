package com.eneik.inspector;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.eneik.factory.retrieval.RetrievalSelectionRepository;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

class RetrievalInspectionControllerTest {

    private RetrievalSelectionRepository.InMemory repository;
    private RetrievalInspectionController controller;

    @BeforeEach
    void setUp() {
        repository = new RetrievalSelectionRepository.InMemory();
        controller = new RetrievalInspectionController(repository);
        repository.addRun("run-1", Instant.parse("2026-01-01T00:00:00Z"), List.of(
                RetrievalSelectionRepository.slot(2, "ENT-002", "SLOT-01", "2.5", "2.5", "T2"),
                RetrievalSelectionRepository.slot(1, "ENT-001", "SLOT-00", "5.0", "5.0", "T3")));
        repository.addRun("run-2", Instant.parse("2026-01-02T00:00:00Z"), List.of(
                RetrievalSelectionRepository.slot(1, "ENT-003", "SLOT-02", "1.0", "1.0", "T1")));
        repository.addRun("run-3", Instant.parse("2026-01-02T00:00:00Z"), List.of(
                RetrievalSelectionRepository.slot(1, "ENT-004", "SLOT-03", "1.0", "1.0", "T1")));
    }

    @Test
    void returnsRankedSlotsWithWeightsAndTieBreak() {
        ResponseEntity<?> response = controller.getRun("run-1", true);

        assertEquals(HttpStatus.OK, response.getStatusCode());
        RetrievalInspectionResponse body = (RetrievalInspectionResponse) response.getBody();
        assertNotNull(body);
        assertEquals("run-1", body.getRunId());
        assertEquals(RetrievalInspectionController.TIE_BREAK_DESCRIPTION, body.getTieBreak());
        assertEquals(2, body.getSlots().size());
        assertEquals(1, body.getSlots().get(0).getRank());
        assertEquals("ENT-001", body.getSlots().get(0).getEntityCode());
        assertEquals(0, new BigDecimal("5.0").compareTo(body.getSlots().get(0).getEffectiveWeight()));
        assertEquals(0, new BigDecimal("2.5").compareTo(body.getSlots().get(1).getEffectiveWeight()));
    }

    @Test
    void unknownRunReturns404() {
        ResponseEntity<?> response = controller.getRun("missing", true);

        assertEquals(HttpStatus.NOT_FOUND, response.getStatusCode());
        RetrievalInspectionController.ErrorBody body =
                (RetrievalInspectionController.ErrorBody) response.getBody();
        assertNotNull(body);
        assertEquals("RUN_NOT_FOUND", body.getCode());
    }

    @Test
    void historyRespectsLimitAndStableSort() {
        ResponseEntity<?> response = controller.listRuns(2, true);

        assertEquals(HttpStatus.OK, response.getStatusCode());
        @SuppressWarnings("unchecked")
        List<RetrievalRunSummary> runs = (List<RetrievalRunSummary>) response.getBody();
        assertNotNull(runs);
        assertEquals(2, runs.size());
        assertEquals("run-3", runs.get(0).getRunId());
        assertEquals("run-2", runs.get(1).getRunId());
    }

    @Test
    void historyClampsNonPositiveLimit() {
        ResponseEntity<?> response = controller.listRuns(0, true);

        assertEquals(HttpStatus.OK, response.getStatusCode());
        @SuppressWarnings("unchecked")
        List<RetrievalRunSummary> runs = (List<RetrievalRunSummary>) response.getBody();
        assertNotNull(runs);
        assertEquals(3, runs.size());
    }

    @Test
    void unauthenticatedCallerIsDeniedBeforeDataRead() {
        RetrievalSelectionRepository spy = new RetrievalSelectionRepository() {
            @Override
            public java.util.Optional<List<RankedSlotView>> findRankedSlots(String runId) {
                throw new AssertionError("repository must not be read for unauthenticated caller");
            }

            @Override
            public List<RetrievalRunSummary> findRecentRuns(int limit) {
                throw new AssertionError("repository must not be read for unauthenticated caller");
            }
        };
        RetrievalInspectionController guarded = new RetrievalInspectionController(spy);

        assertEquals(HttpStatus.UNAUTHORIZED, guarded.getRun("run-1", false).getStatusCode());
        assertEquals(HttpStatus.UNAUTHORIZED, guarded.listRuns(10, false).getStatusCode());
    }

    @Test
    void tieBreakDescriptionIsNonEmpty() {
        assertTrue(RetrievalInspectionController.TIE_BREAK_DESCRIPTION.contains("effectiveWeight"));
    }
}
