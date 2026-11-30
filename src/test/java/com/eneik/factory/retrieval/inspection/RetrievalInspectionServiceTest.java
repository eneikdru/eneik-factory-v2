package com.eneik.factory.retrieval.inspection;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class RetrievalInspectionServiceTest {

    private static RankedSlotView slot(String entity, String slotCode, double weight, String tier) {
        return new RankedSlotView(0, entity, slotCode, weight, tier);
    }

    @Test
    void ranksByWeightDescendingAndRenumbers() {
        RetrievalInspectionService service = new RetrievalInspectionService();
        service.recordRun("run-1", "DONE", List.of(
                slot("ENT-002", "SLOT-01", 2.5, "T2"),
                slot("ENT-001", "SLOT-00", 5.0, "T3")));

        RetrievalInspectionView view = service.inspect("run-1");

        assertEquals(2, view.getSlots().size());
        assertEquals("ENT-001", view.getSlots().get(0).getEntityCode());
        assertEquals(1, view.getSlots().get(0).getRank());
        assertEquals(5.0, view.getSlots().get(0).getEffectiveWeight(), 1e-9);
        assertEquals("ENT-002", view.getSlots().get(1).getEntityCode());
        assertEquals(2, view.getSlots().get(1).getRank());
        assertEquals(RetrievalInspectionService.TIE_BREAK_DESCRIPTION, view.getTieBreak());
    }

    @Test
    void breaksTiesByEntityThenSlotCode() {
        RetrievalInspectionService service = new RetrievalInspectionService();
        service.recordRun("run-2", "DONE", List.of(
                slot("ENT-003", "SLOT-02", 2.5, "T2"),
                slot("ENT-003", "SLOT-01", 2.5, "T2"),
                slot("ENT-002", "SLOT-05", 2.5, "T2")));

        List<RankedSlotView> slots = service.inspect("run-2").getSlots();

        assertEquals("ENT-002", slots.get(0).getEntityCode());
        assertEquals("SLOT-01", slots.get(1).getSlotCode());
        assertEquals("SLOT-02", slots.get(2).getSlotCode());
    }

    @Test
    void unknownRunThrows() {
        RetrievalInspectionService service = new RetrievalInspectionService();
        assertThrows(UnknownRunException.class, () -> service.inspect("missing"));
    }

    @Test
    void historyRespectsLimitAndIsStable() {
        RetrievalInspectionService service = new RetrievalInspectionService();
        service.recordRun("run-a", "DONE", List.of());
        service.recordRun("run-b", "DONE", List.of());
        service.recordRun("run-c", "DONE", List.of());

        List<RunSummaryView> limited = service.history(2);
        assertEquals(2, limited.size());
        assertEquals("run-c", limited.get(0).getRunId());
        assertEquals("run-b", limited.get(1).getRunId());

        assertEquals(3, service.history(10).size());
        assertTrue(service.history(0).isEmpty());
    }

    @Test
    void negativeLimitIsRejected() {
        RetrievalInspectionService service = new RetrievalInspectionService();
        assertThrows(IllegalArgumentException.class, () -> service.history(-1));
    }
}
