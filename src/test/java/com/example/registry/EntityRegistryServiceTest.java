package com.example.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.List;
import org.junit.jupiter.api.Test;

class EntityRegistryServiceTest {

    private static final String CATALOGUE = """
            {
              "entities": [
                { "code": "ENT-003", "slot": "SLOT-01" },
                { "code": "ENT-001", "slot": "SLOT-01" },
                { "code": "ENT-002", "slot": "SLOT-00" }
              ]
            }
            """;

    @Test
    void ingestsCatalogueAndExposesCodesOnly() {
        EntityRegistryService service = new EntityRegistryService();
        service.ingestJson(CATALOGUE);
        assertEquals(3, service.size());
        assertEquals("SLOT-01", service.findByCode("ENT-001").getSlot());
        assertNull(service.findByCode("ENT-999"));
    }

    @Test
    void slotQueryReturnsStableDeterministicOrder() {
        EntityRegistryService service = new EntityRegistryService();
        service.ingestJson(CATALOGUE);
        List<String> slotOne = service.codesForSlot("SLOT-01");
        assertEquals(List.of("ENT-001", "ENT-003"), slotOne);
        assertEquals(slotOne, service.codesForSlot("SLOT-01"));
    }

    @Test
    void reingestionIsIdempotent() {
        EntityRegistryService service = new EntityRegistryService();
        service.ingestJson(CATALOGUE);
        int firstSize = service.size();
        List<String> firstSlot = service.codesForSlot("SLOT-01");

        service.ingestJson(CATALOGUE);

        assertEquals(firstSize, service.size());
        assertEquals(firstSlot, service.codesForSlot("SLOT-01"));
    }
}
