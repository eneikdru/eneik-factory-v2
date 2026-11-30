package com.example.registry;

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
        List<EntityRegistryEntry> entries = List.of(
                new EntityRegistryEntry("ENT-001", "SLOT-ALPHA", "T3", 5.0, 8.0),
                new EntityRegistryEntry("ENT-002", "SLOT-ALPHA", "T3", 5.0, 8.0),
                new EntityRegistryEntry("ENT-010", "SLOT-BETA", "T2", 2.5, 4.0),
                new EntityRegistryEntry("ENT-042", "SLOT-GAMMA", "T1", 1.0, 1.5),
                new EntityRegistryEntry("ENT-043", "SLOT-GAMMA", "T1", 1.0, 1.5));
        service = new EntityRegistryService(new InMemoryEntityRegistry(entries));
    }

    @Test
    void resolvesKnownCodeToOwningSlot() {
        EntityRegistryEntry entry = service.resolveCode("ENT-042");
        assertEquals("SLOT-GAMMA", entry.slot());
        assertEquals("T1", entry.tier());
    }

    @Test
    void unknownCodeYieldsCodedNotFound() {
        RegistryException ex = assertThrows(RegistryException.class,
                () -> service.resolveCode("ENT-999"));
        assertEquals(RegistryErrorCode.REGISTRY_CODE_NOT_FOUND, ex.errorCode());
    }

    @Test
    void malformedCodeYieldsCodedBadRequest() {
        RegistryException ex = assertThrows(RegistryException.class,
                () -> service.resolveCode("not-a-code"));
        assertEquals(RegistryErrorCode.REGISTRY_CODE_MALFORMED, ex.errorCode());
    }

    @Test
    void slotResolvesAllMemberCodesInStableOrder() {
        List<String> codes = service.resolveSlot("SLOT-ALPHA");
        assertEquals(List.of("ENT-001", "ENT-002"), codes);
    }

    @Test
    void unknownSlotYieldsCodedNotFound() {
        RegistryException ex = assertThrows(RegistryException.class,
                () -> service.resolveSlot("SLOT-OMEGA"));
        assertEquals(RegistryErrorCode.REGISTRY_SLOT_NOT_FOUND, ex.errorCode());
    }

    @Test
    void t1NeverExceedsCeilingUnderAnyMultiplier() {
        EntityRegistryEntry t1 = service.resolveCode("ENT-042");
        double[] multipliers = {0.0, 0.5, 1.0, 2.0, 10.0, 1000.0};
        for (double m : multipliers) {
            double effective = t1.effectiveWeight(m);
            assertTrue(effective <= 1.5, "T1 exceeded ceiling at multiplier " + m);
        }
    }

    @Test
    void tierOrderingHoldsAtBaseWeights() {
        double t3 = service.resolveCode("ENT-001").effectiveWeight(1.0);
        double t2 = service.resolveCode("ENT-010").effectiveWeight(1.0);
        double t1 = service.resolveCode("ENT-042").effectiveWeight(1.0);
        assertTrue(t3 > t2);
        assertTrue(t2 > t1);
    }

    @Test
    void responseCarriesNoRealNameField() {
        EntityRegistryEntry entry = service.resolveCode("ENT-042");
        for (var component : EntityRegistryEntry.class.getRecordComponents()) {
            assertFalse(component.getName().toLowerCase().contains("name"),
                    "registry entry must not expose a name field");
        }
        assertEquals("ENT-042", entry.code());
    }
}
