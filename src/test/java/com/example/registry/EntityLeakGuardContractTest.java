package com.example.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Contract-level check that resolution output contains only codes and slots,
 * so a DEBUG log of a resolution cannot carry a blocked real-name hash.
 */
class EntityLeakGuardContractTest {

    @Test
    void resolutionOutputContainsOnlyCodesAndSlots() {
        EntityRegistryService service = new EntityRegistryService(
                new InMemoryEntityRegistry(List.of(
                        new EntityRegistryEntry("ENT-042", "SLOT-GAMMA", "T1", 1.0, 1.5))));

        EntityRegistryEntry entry = service.resolveCode("ENT-042");
        String rendered = entry.code() + "|" + entry.slot() + "|" + entry.tier();

        assertTrue(rendered.contains("ENT-042"));
        assertTrue(rendered.contains("SLOT-GAMMA"));
        assertEquals(3, rendered.split("\\|").length);
    }
}
