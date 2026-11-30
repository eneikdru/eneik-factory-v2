package com.example.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class EntityRegistryServiceTest {

    private static EntityRegistryService service() {
        return new EntityRegistryService(List.of(
                new EntityRecord("ENT-042", "slot-alpha", "T2", 2.5),
                new EntityRecord("ENT-007", "slot-alpha", "T1", 1.0),
                new EntityRecord("ENT-100", "slot-beta", "T3", 5.0)));
    }

    @Test
    void resolvesKnownCodeToOwningSlotAndCodedMetadata() {
        EntityRecord record = service().resolveCode("ENT-042");
        assertEquals("ENT-042", record.code());
        assertEquals("slot-alpha", record.slot());
        assertEquals("T2", record.tier());
        assertEquals(2.5, record.effectiveWeight(), 1e-9);
    }

    @Test
    void recordHasNoRealNameField() {
        for (var component : EntityRecord.class.getRecordComponents()) {
            assertFalse(component.getName().toLowerCase().contains("name"),
                    "EntityRecord must not expose a real-name field: " + component.getName());
        }
    }

    @Test
    void malformedCodeYieldsCoded400() {
        RegistryException ex = assertThrows(RegistryException.class,
                () -> service().resolveCode("not-a-code"));
        assertEquals(RegistryError.MALFORMED_CODE, ex.error());
        assertEquals("REG-400-MALFORMED-CODE", ex.errorIdentifier());
    }

    @Test
    void unknownCodeYieldsCoded404() {
        RegistryException ex = assertThrows(RegistryException.class,
                () -> service().resolveCode("ENT-999"));
        assertEquals(RegistryError.UNKNOWN_CODE, ex.error());
        assertEquals("REG-404-UNKNOWN-CODE", ex.errorIdentifier());
    }

    @Test
    void slotResolvesAllMemberCodesInStableOrder() {
        List<String> codes = service().resolveSlot("slot-alpha");
        assertEquals(List.of("ENT-007", "ENT-042"), codes);
        assertEquals(codes, service().resolveSlot("slot-alpha"));
    }

    @Test
    void unknownSlotYieldsCoded404() {
        RegistryException ex = assertThrows(RegistryException.class,
                () -> service().resolveSlot("slot-missing"));
        assertEquals(RegistryError.UNKNOWN_SLOT, ex.error());
        assertEquals("REG-404-UNKNOWN-SLOT", ex.errorIdentifier());
    }

    @Test
    void malformedSlotYieldsCoded400() {
        RegistryException ex = assertThrows(RegistryException.class,
                () -> service().resolveSlot("  "));
        assertEquals(RegistryError.MALFORMED_SLOT, ex.error());
        assertEquals("REG-400-MALFORMED-SLOT", ex.errorIdentifier());
    }

    @Test
    void findCodeIsNonThrowing() {
        assertTrue(service().findCode("ENT-042").isPresent());
        assertTrue(service().findCode("ENT-999").isEmpty());
        assertTrue(service().findCode("bad").isEmpty());
    }
}
