package com.example.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class CodedEntityRegistryTest {

    private static CodedEntityRegistry registry() {
        return new CodedEntityRegistry(List.of(
                new RegistryEntry("ENT-042", "SLOT-001", Map.of("kind", "coded")),
                new RegistryEntry("ENT-007", "SLOT-001", Map.of("kind", "coded")),
                new RegistryEntry("ENT-100", "SLOT-002", Map.of("kind", "coded"))));
    }

    @Test
    void resolvesKnownCodeToSlotAndCodedMetadata() {
        RegistryEntry entry = registry().resolveCode("ENT-042");
        assertEquals("SLOT-001", entry.slot());
        assertEquals("coded", entry.metadata().get("kind"));
        assertFalse(entry.metadata().containsKey("realName"));
    }

    @Test
    void unknownCodeYieldsCoded404() {
        RegistryException ex = assertThrows(RegistryException.class,
                () -> registry().resolveCode("ENT-999"));
        assertEquals(RegistryError.UNKNOWN_CODE, ex.error());
        assertEquals(404, ex.error().httpStatus());
        assertEquals("REGISTRY_UNKNOWN_CODE", ex.getMessage());
    }

    @Test
    void malformedCodeYieldsCoded400() {
        RegistryException ex = assertThrows(RegistryException.class,
                () -> registry().resolveCode("not-a-code"));
        assertEquals(RegistryError.MALFORMED_CODE, ex.error());
        assertEquals(400, ex.error().httpStatus());
    }

    @Test
    void slotResolvesAllMemberCodesInStableOrder() {
        List<String> codes = registry().resolveSlot("SLOT-001");
        assertEquals(List.of("ENT-007", "ENT-042"), codes);
    }

    @Test
    void unknownSlotYieldsCoded404() {
        RegistryException ex = assertThrows(RegistryException.class,
                () -> registry().resolveSlot("SLOT-999"));
        assertEquals(RegistryError.UNKNOWN_SLOT, ex.error());
    }

    @Test
    void malformedSlotYieldsCoded400() {
        RegistryException ex = assertThrows(RegistryException.class,
                () -> registry().resolveSlot("bad"));
        assertEquals(RegistryError.MALFORMED_SLOT, ex.error());
    }

    @Test
    void errorMessagesCarryNoStackTraceOrFileContent() {
        RegistryException ex = assertThrows(RegistryException.class,
                () -> registry().resolveCode("ENT-999"));
        assertTrue(ex.getMessage().matches("REGISTRY_[A-Z_]+"));
        assertFalse(ex.getMessage().contains("/"));
    }
}
