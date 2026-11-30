package com.eneik.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

class EntityRegistryTest {

    private static final int ENTITY_COUNT = 86;

    private static String codedId(int ordinal) {
        return String.format("ENT-%03d", ordinal);
    }

    private static EntityRegistry fullRegistry() {
        Map<String, EntityRecord> records = new LinkedHashMap<>();
        for (int i = 1; i <= ENTITY_COUNT; i++) {
            String id = codedId(i);
            Tier tier = Tier.values()[(i - 1) % Tier.values().length];
            String slot = String.format("SLOT-%02d", (i - 1) % 13);
            records.put(id, new EntityRecord(id, slot, tier, tier.baseWeight(), tier.baseWeight()));
        }
        return new EntityRegistry(records);
    }

    @Test
    void resolvesKnownCodedIdWithSlotTierAndWeights() {
        EntityRegistry registry = fullRegistry();

        RegistryLookupResult result = registry.lookup("ENT-042");

        assertTrue(result.isFound());
        EntityRecord record = result.record().orElseThrow();
        assertEquals("ENT-042", record.codedId());
        assertEquals("SLOT-02", record.slot());
        assertEquals(Tier.T3, record.tier());
        assertEquals(5.0, record.baseWeight(), 1e-9);
        assertEquals(5.0, record.effectiveWeight(), 1e-9);
    }

    @Test
    void resolvedRecordExposesNoNameField() {
        EntityRegistry registry = fullRegistry();
        EntityRecord record = registry.lookup("ENT-042").record().orElseThrow();

        for (var method : EntityRecord.class.getMethods()) {
            String name = method.getName().toLowerCase();
            assertFalse(name.contains("name"),
                    "EntityRecord must not expose a name accessor: " + method.getName());
        }
        assertNotNull(record.codedId());
    }

    @Test
    void unknownCodedIdReturnsNotFoundWithoutException() {
        EntityRegistry registry = fullRegistry();

        RegistryLookupResult result = registry.lookup("ENT-999");

        assertFalse(result.isFound());
        assertTrue(result.record().isEmpty());
        assertEquals("ENT-999", result.requestedId());
    }

    @Test
    void nullCodedIdReturnsNotFoundWithoutException() {
        EntityRegistry registry = fullRegistry();

        RegistryLookupResult result = registry.lookup(null);

        assertFalse(result.isFound());
        assertTrue(result.record().isEmpty());
    }

    @Test
    void enumeratesExactlyEnt001ThroughEnt086() {
        EntityRegistry registry = fullRegistry();

        Set<String> expected = new TreeSet<>();
        for (int i = 1; i <= ENTITY_COUNT; i++) {
            expected.add(codedId(i));
        }

        assertEquals(expected, registry.codedIds());
        assertEquals(ENTITY_COUNT, registry.size());
    }

    @Test
    void concurrentReadsReturnIdenticalImmutableResults() throws Exception {
        EntityRegistry registry = fullRegistry();
        ExecutorService pool = Executors.newFixedThreadPool(8);
        try {
            List<Callable<EntityRecord>> tasks = new ArrayList<>();
            for (int i = 0; i < 64; i++) {
                tasks.add(() -> registry.lookup("ENT-042").record().orElseThrow());
            }
            List<Future<EntityRecord>> futures = pool.invokeAll(tasks);
            EntityRecord first = futures.get(0).get(5, TimeUnit.SECONDS);
            for (Future<EntityRecord> future : futures) {
                EntityRecord observed = future.get(5, TimeUnit.SECONDS);
                assertEquals(first, observed);
                assertSame(first, observed);
            }
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void rejectsKeyThatDoesNotMatchRecordCodedId() {
        Map<String, EntityRecord> records = new LinkedHashMap<>();
        records.put("ENT-001", new EntityRecord("ENT-002", "SLOT-00", Tier.T1, 1.0, 1.0));

        try {
            new EntityRegistry(records);
            throw new AssertionError("expected IllegalArgumentException");
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("ENT-001"));
        }
    }
}
