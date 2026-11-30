package com.example.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class EntityRegistryServiceTest {

    private EntityRegistryService service;

    @BeforeEach
    void setUp() throws Exception {
        String json = """
                {
                  "entities": [
                    {"code":"ENT-042","slot":"SLOT-ALPHA","tier":"T3","base_weight":5.0,"max_weight":8.0,"metadata":{"kind":"core"}},
                    {"code":"ENT-043","slot":"SLOT-ALPHA","tier":"T2","base_weight":2.5,"max_weight":4.0,"metadata":{"kind":"support"}},
                    {"code":"ENT-044","slot":"SLOT-ALPHA","tier":"T1","base_weight":1.0,"max_weight":1.5,"metadata":{"kind":"leaf"}}
                  ]
                }
                """;
        service = new EntityRegistryService(new ObjectMapper().readTree(json));
    }

    @Test
    void resolvesKnownCodeToSlot() {
        Optional<EntityRecord> record = service.resolveCode("ENT-042");
        assertTrue(record.isPresent());
        assertEquals("SLOT-ALPHA", record.get().slot());
        assertEquals("T3", record.get().tier());
        assertEquals(5.0, record.get().baseWeight(), 1e-9);
        assertEquals(8.0, record.get().maxWeight(), 1e-9);
        assertFalse(record.get().metadata().containsKey("real_name"));
    }

    @Test
    void unknownCodeIsEmpty() {
        assertTrue(service.resolveCode("ENT-999").isEmpty());
    }

    @Test
    void slotReturnsStableSortedCodes() {
        Optional<List<String>> codes = service.resolveSlot("SLOT-ALPHA");
        assertTrue(codes.isPresent());
        assertEquals(List.of("ENT-042", "ENT-043", "ENT-044"), codes.get());
    }

    @Test
    void unknownSlotIsEmpty() {
        assertTrue(service.resolveSlot("SLOT-OMEGA").isEmpty());
    }
}
