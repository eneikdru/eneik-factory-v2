package com.example.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class EntityRegistryServiceTest {

    private EntityRegistryService service;

    @BeforeEach
    void setUp() {
        service = EntityRegistryService.fromClasspath("registry/entities.json");
    }

    @Test
    void resolvesKnownCodeToSlotAndCodedMetadata() {
        EntityRecord record = service.resolveCode("ENT-042");
        assertEquals("ENT-042", record.code());
        assertEquals("SLOT-001", record.slot());
        assertEquals("T2", record.metadata().get("tier"));
        assertFalse(record.metadata().containsKey("name"));
        assertFalse(record.metadata().containsKey("realName"));
    }

    @Test
    void unknownCodeYieldsCoded404() {
        RegistryException ex = assertThrows(RegistryException.class, () -> service.resolveCode("ENT-999"));
        assertEquals(RegistryError.UNKNOWN_CODE, ex.error());
        assertEquals(404, ex.error().httpStatus());
        assertEquals("ERR_UNKNOWN_CODE", ex.getMessage());
    }

    @Test
    void malformedCodeYieldsCoded400() {
        RegistryException ex = assertThrows(RegistryException.class, () -> service.resolveCode("not-a-code"));
        assertEquals(RegistryError.INVALID_CODE, ex.error());
        assertEquals(400, ex.error().httpStatus());
    }

    @Test
    void nullCodeYieldsCoded400() {
        RegistryException ex = assertThrows(RegistryException.class, () -> service.resolveCode(null));
        assertEquals(RegistryError.INVALID_CODE, ex.error());
    }

    @Test
    void slotResolvesAllMemberCodesInStableOrder() {
        List<String> members = service.resolveSlot("SLOT-001");
        assertEquals(List.of("ENT-042", "ENT-043"), members);
        assertEquals(members, service.resolveSlot("SLOT-001"));
    }

    @Test
    void unknownSlotYieldsCoded404() {
        RegistryException ex = assertThrows(RegistryException.class, () -> service.resolveSlot("SLOT-999"));
        assertEquals(RegistryError.UNKNOWN_SLOT, ex.error());
    }

    @Test
    void malformedSlotYieldsCoded400() {
        RegistryException ex = assertThrows(RegistryException.class, () -> service.resolveSlot("slot-1"));
        assertEquals(RegistryError.INVALID_SLOT, ex.error());
    }

    @Test
    void errorMessagesCarryNoStackTraceOrFileContent() {
        RegistryException ex = assertThrows(RegistryException.class, () -> service.resolveCode("ENT-999"));
        assertTrue(ex.getMessage().startsWith("ERR_"));
        assertFalse(ex.getMessage().contains("/"));
        assertFalse(ex.getMessage().contains(".java"));
    }
}
