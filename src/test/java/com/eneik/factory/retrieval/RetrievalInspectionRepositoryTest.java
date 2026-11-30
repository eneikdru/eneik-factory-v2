package com.eneik.factory.retrieval;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class RetrievalInspectionRepositoryTest {

    @Test
    void ordersByDescendingWeightThenAscendingEntityCode() {
        InMemoryRetrievalInspectionRepository repository = new InMemoryRetrievalInspectionRepository();
        repository.put("run-1", List.of(
                new RetrievalSlot("ENT-010", 1.0, "T1", 0),
                new RetrievalSlot("ENT-005", 5.0, "T3", 0),
                new RetrievalSlot("ENT-002", 5.0, "T3", 0)));

        RetrievalInspection inspection = repository.findByRunId("run-1").orElseThrow();
        List<RetrievalSlot> slots = inspection.getSlots();
        assertEquals("ENT-002", slots.get(0).getEntityCode());
        assertEquals("ENT-005", slots.get(1).getEntityCode());
        assertEquals("ENT-010", slots.get(2).getEntityCode());
        assertEquals(1, slots.get(0).getRank());
        assertEquals(3, slots.get(2).getRank());
    }

    @Test
    void recentRunIdsAreNewestFirstAndCapped() {
        InMemoryRetrievalInspectionRepository repository = new InMemoryRetrievalInspectionRepository();
        repository.put("run-1", List.of(new RetrievalSlot("ENT-001", 5.0, "T3", 0)));
        repository.put("run-2", List.of(new RetrievalSlot("ENT-001", 5.0, "T3", 0)));
        repository.put("run-3", List.of(new RetrievalSlot("ENT-001", 5.0, "T3", 0)));

        assertEquals(List.of("run-3", "run-2"), repository.recentRunIds(2));
        assertEquals(List.of(), repository.recentRunIds(0));
    }

    @Test
    void unknownRunIsEmpty() {
        InMemoryRetrievalInspectionRepository repository = new InMemoryRetrievalInspectionRepository();
        assertTrue(repository.findByRunId("nope").isEmpty());
    }
}
