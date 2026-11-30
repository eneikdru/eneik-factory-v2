package com.eneik.inspector;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class RetrievalInspectionControllerTest {

    private InMemoryRetrievalInspectionStore store;
    private RetrievalInspectionController controller;

    @BeforeEach
    void setUp() {
        store = new InMemoryRetrievalInspectionStore();
        controller = new RetrievalInspectionController(store);
    }

    private static RetrievalRunView run(String id, Instant createdAt, double... weights) {
        List<RetrievalSlotView> slots = new java.util.ArrayList<>();
        for (int i = 0; i < weights.length; i++) {
            slots.add(new RetrievalSlotView(i, "ENT-" + (i + 1), "T3", weights[i], weights[i]));
        }
        return new RetrievalRunView(id, createdAt, RetrievalInspectionController.TIE_BREAK_DESCRIPTION, slots);
    }

    @Test
    void returnsRankedSlotsWithWeightsAndTieBreakDescription() {
        store.put(run("run-1", Instant.parse("2026-01-01T00:00:00Z"), 1.0, 5.0, 2.5));

        RetrievalRunView view = controller.getRun(true, "run-1");

        assertEquals("run-1", view.getRunId());
        assertEquals(RetrievalInspectionController.TIE_BREAK_DESCRIPTION, view.getTieBreakDescription());
        assertEquals(3, view.getSlots().size());
        assertEquals(5.0, view.getSlots().get(0).getEffectiveWeight(), 1e-9);
        assertEquals(2.5, view.getSlots().get(1).getEffectiveWeight(), 1e-9);
        assertEquals(1.0, view.getSlots().get(2).getEffectiveWeight(), 1e-9);
    }

    @Test
    void unknownRunIdRaisesNotFound() {
        RetrievalRunNotFoundException ex = assertThrows(
                RetrievalRunNotFoundException.class, () -> controller.getRun(true, "missing"));
        assertEquals("missing", ex.getRunId());
    }

    @Test
    void unauthenticatedCallerIsRejectedBeforeAnyRead() {
        store.put(run("run-1", Instant.parse("2026-01-01T00:00:00Z"), 5.0));

        assertThrows(UnauthenticatedCallerException.class, () -> controller.getRun(false, "run-1"));
        assertThrows(UnauthenticatedCallerException.class, () -> controller.getHistory(false, 10));
    }

    @Test
    void historyRespectsLimitAndUsesStableSort() {
        store.put(run("run-a", Instant.parse("2026-01-01T00:00:00Z"), 1.0));
        store.put(run("run-b", Instant.parse("2026-01-02T00:00:00Z"), 1.0));
        store.put(run("run-c", Instant.parse("2026-01-02T00:00:00Z"), 1.0));

        List<RetrievalRunView> first = controller.getHistory(true, 2);
        List<RetrievalRunView> second = controller.getHistory(true, 2);

        assertEquals(2, first.size());
        assertEquals(first.get(0).getRunId(), second.get(0).getRunId());
        assertEquals(first.get(1).getRunId(), second.get(1).getRunId());
        assertEquals("run-c", first.get(0).getRunId());
        assertEquals("run-b", first.get(1).getRunId());
    }

    @Test
    void historyLimitIsClampedToPositiveRange() {
        store.put(run("run-a", Instant.parse("2026-01-01T00:00:00Z"), 1.0));

        assertTrue(controller.getHistory(true, 0).size() <= 1);
        assertTrue(controller.getHistory(true, -5).size() <= 1);
    }
}
