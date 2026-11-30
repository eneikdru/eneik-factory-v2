package com.eneik.factory.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;

class EntityRegistryTest {

    private final EntityRegistry registry = EntityRegistry.canonical();

    @Test
    void resolvesKnownCodedIdWithSlotTierAndWeight() {
        RegistryLookup result = registry.lookup("ENT-042");

        assertTrue(result.isFound());
        CodedEntity entity = result.entity().orElseThrow();
        assertEquals("ENT-042", entity.id());
        assertEquals("SLOT-02", entity.slot());
        assertEquals(Tier.T2, entity.tier());
        assertEquals(2.5, entity.weight(), 0.0001);
    }

    @Test
    void unknownCodedIdReturnsNotFoundWithoutException() {
        RegistryLookup result = registry.lookup("ENT-999");

        assertFalse(result.isFound());
        assertTrue(result.entity().isEmpty());
        assertEquals("ENT-999", result.requestedId());
    }

    @Test
    void nullCodedIdReturnsNotFoundWithoutException() {
        RegistryLookup result = registry.lookup(null);

        assertFalse(result.isFound());
        assertTrue(result.entity().isEmpty());
    }

    @Test
    void enumeratesExactlyEnt001ThroughEnt086() {
        Set<String> expected = new TreeSet<>();
        for (int i = 1; i <= 86; i++) {
            expected.add(String.format("ENT-%03d", i));
        }

        assertEquals(expected, registry.resolvableIds());
        assertEquals(86, registry.size());
    }

    @Test
    void concurrentReadsReturnIdenticalImmutableResults() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(4);
        try {
            List<Callable<CodedEntity>> tasks = new ArrayList<>();
            for (int i = 0; i < 8; i++) {
                tasks.add(() -> registry.lookup("ENT-042").entity().orElseThrow());
            }
            List<Future<CodedEntity>> futures = pool.invokeAll(tasks);
            CodedEntity first = futures.get(0).get();
            for (Future<CodedEntity> future : futures) {
                assertEquals(first, future.get());
            }
        } finally {
            pool.shutdownNow();
        }
    }
}
