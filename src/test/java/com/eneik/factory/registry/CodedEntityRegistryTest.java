package com.eneik.factory.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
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

class CodedEntityRegistryTest {

    private final CodedEntityRegistry registry = CodedEntityRegistry.canonical();

    @Test
    void resolvesKnownCodedIdToSlotTierAndWeights() {
        EntityResolution resolution = registry.resolve("ENT-042");
        assertTrue(resolution.isFound());
        CodedEntity entity = resolution.entity().orElseThrow();
        assertEquals("ENT-042", entity.entityId());
        assertEquals("SLOT-02", entity.slotId());
        assertEquals(Tier.T2, entity.tier());
        assertEquals(2.5, entity.baseWeight(), 1e-9);
        assertEquals(4.0, entity.weightCeiling(), 1e-9);
    }

    @Test
    void unknownCodedIdReturnsNotFoundWithoutException() {
        assertFalse(registry.resolve("ENT-999").isFound());
        assertFalse(registry.resolve("not-a-coded-id").isFound());
        assertFalse(registry.resolve(null).isFound());
    }

    @Test
    void enumeratesExactlyEnt001ThroughEnt086() {
        Set<String> expected = new TreeSet<>();
        for (int i = 1; i <= 86; i++) {
            expected.add(String.format("ENT-%03d", i));
        }
        assertEquals(expected, registry.entityIds());
        assertEquals(86, registry.entityIds().size());
    }

    @Test
    void rejectsMalformedCodedIdsWithoutThrowing() {
        assertFalse(registry.resolve("").isFound());
        assertFalse(registry.resolve("ENT-42").isFound());
        assertFalse(registry.resolve("ENT-0042").isFound());
        assertFalse(registry.resolve("ent-042").isFound());
        assertFalse(registry.resolve("ENT-087").isFound());
        assertFalse(registry.resolve("ENT-000").isFound());
        assertFalse(registry.resolve(" ENT-042").isFound());
    }

    @Test
    void everyResolvedEntityRespectsItsTierCeiling() {
        for (String id : registry.entityIds()) {
            CodedEntity entity = registry.resolve(id).entity().orElseThrow();
            assertTrue(entity.baseWeight() <= entity.weightCeiling(),
                    id + " base weight exceeds its ceiling");
            switch (entity.tier()) {
                case T1 -> assertTrue(entity.weightCeiling() <= 1.5,
                        id + " T1 ceiling must never exceed 1.5");
                case T2 -> assertTrue(entity.weightCeiling() <= 4.0,
                        id + " T2 ceiling must never exceed 4.0");
                case T3 -> assertTrue(entity.weightCeiling() <= 8.0,
                        id + " T3 ceiling must never exceed 8.0");
                default -> throw new AssertionError("unexpected tier for " + id);
            }
        }
    }

    @Test
    void entityIdsViewIsUnmodifiable() {
        assertThrows(UnsupportedOperationException.class,
                () -> registry.entityIds().add("ENT-999"));
    }

    @Test
    void concurrentReadsReturnIdenticalImmutableResults() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(4);
        try {
            List<Callable<CodedEntity>> tasks = new ArrayList<>();
            for (int i = 0; i < 8; i++) {
                tasks.add(() -> registry.resolve("ENT-042").entity().orElseThrow());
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
