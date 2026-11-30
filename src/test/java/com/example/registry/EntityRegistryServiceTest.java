package com.example.registry;

import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class EntityRegistryServiceTest {

    private static EntityRecord record(String code, String slot) {
        return new EntityRecord(code, slot, 1.0, 1.5);
    }

    @Test
    void slotQueryReturnsMembersInStableCodeOrder() {
        EntityRegistryService registry = new EntityRegistryService();
        registry.replaceAll(Arrays.asList(
                record("ENT-003", "SLOT-02"),
                record("ENT-001", "SLOT-02"),
                record("ENT-002", "SLOT-02")));

        List<EntityRecord> members = registry.bySlot("SLOT-02");
        assertEquals(3, members.size());
        assertEquals("ENT-001", members.get(0).getCode());
        assertEquals("ENT-002", members.get(1).getCode());
        assertEquals("ENT-003", members.get(2).getCode());
    }

    @Test
    void reingestionIsIdempotent() {
        EntityRegistryService registry = new EntityRegistryService();
        List<EntityRecord> records = Arrays.asList(
                record("ENT-001", "SLOT-00"),
                record("ENT-002", "SLOT-01"));

        registry.replaceAll(records);
        int firstSize = registry.size();
        registry.replaceAll(records);

        assertEquals(firstSize, registry.size());
        assertEquals(2, registry.size());
    }

    @Test
    void duplicateCodeIsRejected() {
        EntityRegistryService registry = new EntityRegistryService();
        RegistryException ex = assertThrows(RegistryException.class, () -> registry.replaceAll(Arrays.asList(
                record("ENT-001", "SLOT-00"),
                record("ENT-001", "SLOT-01"))));
        assertEquals(RegistryError.DUPLICATE_CODE, ex.getError());
    }
}
