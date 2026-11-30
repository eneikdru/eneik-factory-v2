package com.eneik.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Field;
import java.util.List;
import org.junit.jupiter.api.Test;

class RegistryLookupServiceTest {

    private final RegistryLookupService service = new RegistryLookupService(EntityRegistry.canonical());

    @Test
    void resolvesKnownCodeToOwningSlotAndCodedMetadata() {
        EntityResolution resolution = service.resolveEntity("ENT-042");
        assertEquals("ENT-042", resolution.code());
        assertEquals("SLOT-05", resolution.slot());
        assertEquals(Tier.T3, resolution.tier());
        assertEquals(5.0, resolution.baseWeight(), 1e-9);
        assertEquals(5.0, resolution.effectiveWeight(), 1e-9);
    }

    @Test
    void resolutionTypeHasNoRealNameField() {
        for (Field field : EntityResolution.class.getDeclaredFields()) {
            String name = field.getName().toLowerCase();
            assertFalse(name.contains("name"), "unexpected name-bearing field: " + field.getName());
        }
    }

    @Test
    void unknownWellFormedCodeYieldsCodedNotFound() {
        RegistryLookupException error = assertThrows(
                RegistryLookupException.class, () -> service.resolveEntity("ENT-999"));
        assertEquals(RegistryErrorCode.ENTITY_NOT_FOUND, error.errorCode());
        assertEquals("REG-404-ENTITY", error.errorCode().identifier());
        assertEquals("ENT-999", error.requestedId());
    }

    @Test
    void malformedCodeYieldsCodedBadRequest() {
        RegistryLookupException error = assertThrows(
                RegistryLookupException.class, () -> service.resolveEntity("not-a-code"));
        assertEquals(RegistryErrorCode.MALFORMED_CODE, error.errorCode());
        assertEquals("REG-400-CODE", error.errorCode().identifier());
    }

    @Test
    void slotResolutionReturnsAllMembersInStableOrder() {
        SlotResolution first = service.resolveSlot("SLOT-05");
        SlotResolution second = service.resolveSlot("SLOT-05");
        assertEquals(first.memberCodes(), second.memberCodes());
        List<String> members = first.memberCodes();
        assertFalse(members.isEmpty());
        for (int index = 1; index < members.size(); index++) {
            assertTrue(members.get(index - 1).compareTo(members.get(index)) < 0,
                    "member codes must be strictly ascending");
        }
        assertTrue(members.contains("ENT-042"));
    }

    @Test
    void unknownSlotYieldsCodedNotFound() {
        RegistryLookupException error = assertThrows(
                RegistryLookupException.class, () -> service.resolveSlot("SLOT-99"));
        assertEquals(RegistryErrorCode.SLOT_NOT_FOUND, error.errorCode());
        assertEquals("REG-404-SLOT", error.errorCode().identifier());
    }

    @Test
    void malformedSlotYieldsCodedBadRequest() {
        RegistryLookupException error = assertThrows(
                RegistryLookupException.class, () -> service.resolveSlot("slot-five"));
        assertEquals(RegistryErrorCode.MALFORMED_SLOT, error.errorCode());
        assertEquals("REG-400-SLOT", error.errorCode().identifier());
    }
}
