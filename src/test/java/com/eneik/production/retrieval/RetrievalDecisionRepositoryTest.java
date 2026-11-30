package com.eneik.production.retrieval;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class RetrievalDecisionRepositoryTest {

    @Test
    void degradedRunRequiresFailedSlotId() {
        assertThrows(IllegalArgumentException.class,
                () -> new RetrievalRun("run-1", "hash", "slot-id-asc", true, null));
    }

    @Test
    void degradedRunKeepsFailedSlotId() {
        RetrievalRun run = new RetrievalRun("run-1", "hash", "slot-id-asc", true, "SLOT-07");
        assertTrue(run.degraded());
        assertEquals("SLOT-07", run.failedSlotId());
    }

    @Test
    void selectionKeepsEffectiveWeight() {
        RetrievalSelection selection = new RetrievalSelection("SLOT-03", 5.0d);
        assertEquals("SLOT-03", selection.slotId());
        assertEquals(5.0d, selection.effectiveWeight(), 1e-9d);
    }

    @Test
    void selectionsCanBeOrderedByWeight() {
        List<RetrievalSelection> selections = List.of(
                new RetrievalSelection("SLOT-01", 1.0d),
                new RetrievalSelection("SLOT-03", 5.0d),
                new RetrievalSelection("SLOT-02", 2.5d));
        List<RetrievalSelection> ordered = selections.stream()
                .sorted((a, b) -> Double.compare(b.effectiveWeight(), a.effectiveWeight()))
                .toList();
        assertEquals("SLOT-03", ordered.get(0).slotId());
        assertEquals("SLOT-02", ordered.get(1).slotId());
        assertEquals("SLOT-01", ordered.get(2).slotId());
    }
}
