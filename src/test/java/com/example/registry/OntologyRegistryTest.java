package com.example.registry;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OntologyRegistryTest {

    @Test
    void queriesBySlotReturnCodesInStableOrder() {
        OntologyRegistry registry = OntologyRegistry.from(List.of(
                new OntologyEntity("ENT-003", "SLOT-02", "T1"),
                new OntologyEntity("ENT-001", "SLOT-02", "T3"),
                new OntologyEntity("ENT-002", "SLOT-02", "T2"),
                new OntologyEntity("ENT-004", "SLOT-05", "T2")));

        assertEquals(List.of("ENT-001", "ENT-002", "ENT-003"), registry.codesForSlot("SLOT-02"));
        assertEquals(List.of("ENT-004"), registry.codesForSlot("SLOT-05"));
        assertTrue(registry.codesForSlot("SLOT-12").isEmpty());
    }

    @Test
    void lookupByCodeReturnsBoundSlot() {
        OntologyRegistry registry = OntologyRegistry.from(List.of(
                new OntologyEntity("ENT-007", "SLOT-04", "T2")));

        assertTrue(registry.findByCode("ENT-007").isPresent());
        assertEquals("SLOT-04", registry.findByCode("ENT-007").get().getSlot());
        assertTrue(registry.findByCode("ENT-999").isEmpty());
    }
}
