package com.eneik.factory.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class RegistryLookupServiceTest {

    private final RegistryLookupService service = RegistryLookupService.canonical();

    @Test
    void resolvesKnownCodeToOwningSlotAndCodedMetadata() {
        RegistryLookupResult result = service.resolveCode("ENT-042");
        assertTrue(result.isFound());
        CodedEntity entity = result.entity().orElseThrow();
        assertEquals("ENT-042", entity.entityId());
        assertEquals("SLOT-05", entity.slotId());
        assertEquals(Tier.T1, entity.tier());
        assertEquals(1.0, entity.baseWeight(), 1e-9);
        assertEquals(1.5, entity.weightCeiling(), 1e-9);
        assertTrue(result.errorCode().isEmpty());
    }

    @Test
    void unknownCodeReturnsCodedNotFoundError() {
        RegistryLookupResult result = service.resolveCode("ENT-999");
        assertFalse(result.isFound());
        assertEquals(RegistryLookupService.ERROR_ENTITY_NOT_FOUND, result.errorCode().orElseThrow());
        assertTrue(result.entity().isEmpty());
    }

    @Test
    void malformedCodeReturnsCodedInvalidError() {
        assertEquals(RegistryLookupService.ERROR_INVALID_CODE,
                service.resolveCode("not-a-code").errorCode().orElseThrow());
        assertEquals(RegistryLookupService.ERROR_INVALID_CODE,
                service.resolveCode(null).errorCode().orElseThrow());
        assertEquals(RegistryLookupService.ERROR_INVALID_CODE,
                service.resolveCode("ENT-42").errorCode().orElseThrow());
    }

    @Test
    void resolvesSlotToAllMemberCodesInStableOrder() {
        SlotResolution result = service.resolveSlot("SLOT-05");
        assertTrue(result.isFound());
        assertEquals("SLOT-05", result.slotId().orElseThrow());
        List<String> members = new ArrayList<>(result.memberCodes());
        assertEquals(List.of("ENT-036", "ENT-037", "ENT-038", "ENT-039", "ENT-040", "ENT-041", "ENT-042"), members);
        assertEquals(7, members.size());
    }

    @Test
    void slotMembershipIsStableAcrossRepeatedLookups() {
        Set<String> first = service.resolveSlot("SLOT-00").memberCodes();
        Set<String> second = service.resolveSlot("SLOT-00").memberCodes();
        assertEquals(new ArrayList<>(first), new ArrayList<>(second));
    }

    @Test
    void unknownSlotReturnsCodedNotFoundError() {
        SlotResolution result = service.resolveSlot("SLOT-99");
        assertFalse(result.isFound());
        assertEquals(RegistryLookupService.ERROR_SLOT_NOT_FOUND, result.errorCode().orElseThrow());
        assertTrue(result.memberCodes().isEmpty());
    }

    @Test
    void malformedSlotReturnsCodedInvalidError() {
        assertEquals(RegistryLookupService.ERROR_INVALID_CODE,
                service.resolveSlot("slot-5").errorCode().orElseThrow());
        assertEquals(RegistryLookupService.ERROR_INVALID_CODE,
                service.resolveSlot(null).errorCode().orElseThrow());
    }
}
