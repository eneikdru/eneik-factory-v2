package com.eneik.factory.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class RegistryLookupServiceTest {

    private final RegistryLookupService service = RegistryLookupService.canonical();

    @Test
    void resolvesKnownCodeToSlotAndCodedMetadata() {
        RegistryLookupResult result = service.resolveEntity("ENT-042");
        assertTrue(result.isFound());
        RegistryLookupService.CodedEntityView view =
                (RegistryLookupService.CodedEntityView) result.view().orElseThrow();
        assertEquals("ENT-042", view.code());
        assertEquals("SLOT-05", view.slot());
        assertEquals("T1", view.tier());
        assertEquals(1.0, view.baseWeight(), 1e-9);
        assertEquals(1.5, view.maxWeight(), 1e-9);
    }

    @Test
    void unknownCodeReturnsCodedNotFoundError() {
        RegistryLookupResult result = service.resolveEntity("ENT-999");
        assertFalse(result.isFound());
        assertEquals(RegistryLookupService.ERROR_ENTITY_NOT_FOUND, result.errorCode().orElseThrow());
    }

    @Test
    void malformedCodeReturnsCodedInvalidError() {
        assertEquals(RegistryLookupService.ERROR_INVALID_CODE,
                service.resolveEntity("not-a-code").errorCode().orElseThrow());
        assertEquals(RegistryLookupService.ERROR_INVALID_CODE,
                service.resolveEntity(null).errorCode().orElseThrow());
        assertEquals(RegistryLookupService.ERROR_INVALID_CODE,
                service.resolveEntity("ENT-42").errorCode().orElseThrow());
    }

    @Test
    void resolvesSlotToMemberCodesInStableOrder() {
        RegistryLookupResult result = service.resolveSlot("SLOT-05");
        assertTrue(result.isFound());
        RegistryLookupService.SlotView view =
                (RegistryLookupService.SlotView) result.view().orElseThrow();
        assertEquals("SLOT-05", view.slot());
        assertEquals(List.of("ENT-036", "ENT-037", "ENT-038", "ENT-039", "ENT-040", "ENT-041", "ENT-042"),
                view.memberCodes());
    }

    @Test
    void unknownSlotReturnsCodedNotFoundError() {
        assertEquals(RegistryLookupService.ERROR_SLOT_NOT_FOUND,
                service.resolveSlot("SLOT-99").errorCode().orElseThrow());
    }

    @Test
    void malformedSlotReturnsCodedInvalidError() {
        assertEquals(RegistryLookupService.ERROR_INVALID_CODE,
                service.resolveSlot("slot-5").errorCode().orElseThrow());
        assertEquals(RegistryLookupService.ERROR_INVALID_CODE,
                service.resolveSlot(null).errorCode().orElseThrow());
    }
}
