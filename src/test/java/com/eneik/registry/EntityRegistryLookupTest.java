package com.eneik.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class EntityRegistryLookupTest {

    private final EntityRegistry registry = EntityRegistry.canonical();

    @Test
    void resolvesKnownCodeToOwningSlotAndCodedMetadata() {
        RegistryLookupResult result = registry.lookup("ENT-042");

        assertTrue(result.isFound());
        EntityRecord record = result.record().orElseThrow();
        assertEquals("ENT-042", record.entityId());
        assertEquals("SLOT-02", record.slotId());
        assertEquals(Tier.T2, record.tier());
    }

    @Test
    void unknownWellFormedCodeYieldsNotFoundWithoutException() {
        RegistryLookupResult result = registry.lookup("ENT-999");

        assertFalse(result.isFound());
        assertEquals("ENT-999", result.requestedId());
        assertTrue(result.record().isEmpty());
    }

    @Test
    void malformedCodeYieldsCodedErrorIdentifier() {
        RegistryException error = assertThrows(RegistryException.class, () -> registry.lookup("not-a-code"));

        assertEquals(RegistryErrorCode.MALFORMED_CODE, error.errorCode());
        assertEquals("REG-400-MALFORMED-CODE", error.getMessage());
    }

    @Test
    void slotResolutionReturnsAllMembersInStableOrder() {
        SlotResolution first = registry.resolveSlot("SLOT-02");
        SlotResolution second = registry.resolveSlot("SLOT-02");

        assertEquals(first.memberCodes(), second.memberCodes());
        List<String> members = first.memberCodes();
        assertEquals(List.copyOf(new java.util.TreeSet<>(members)), members);
        assertTrue(members.contains("ENT-042"));
        assertEquals(7, members.size());
    }

    @Test
    void unknownSlotYieldsCodedNotFoundIdentifier() {
        RegistryException error = assertThrows(RegistryException.class, () -> registry.resolveSlot("SLOT-99"));

        assertEquals(RegistryErrorCode.UNKNOWN_CODE, error.errorCode());
        assertEquals("REG-404-UNKNOWN-CODE", error.getMessage());
    }

    @Test
    void malformedSlotYieldsCodedBadRequestIdentifier() {
        RegistryException error = assertThrows(RegistryException.class, () -> registry.resolveSlot("slot-2"));

        assertEquals(RegistryErrorCode.MALFORMED_CODE, error.errorCode());
        assertEquals("REG-400-MALFORMED-CODE", error.getMessage());
    }

    @Test
    void everySlotResolvesAndCoversEveryEntityExactlyOnce() {
        int total = 0;
        for (String slotId : registry.slotIds()) {
            total += registry.resolveSlot(slotId).size();
        }
        assertEquals(EntityRegistry.ENTITY_COUNT, total);
        assertEquals(EntityRegistry.SLOT_COUNT, registry.slotIds().size());
    }
}
