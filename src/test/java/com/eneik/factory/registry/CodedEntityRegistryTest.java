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
    void rejectsMalformedCodedIdsInsteadOfResolvingThem() {
        for (String malformed : new String[] {"", "ENT-", "ENT-1", "ENT-0001", "ent-042", "ENT-04x", " ENT-042"}) {
            assertFalse(registry.resolve(malformed).isFound(), "must not resolve: " + malformed);
        }
    }

    @Test
    void rejectsCodedIdsOutsideTheRegisteredRange() {
        assertFalse(registry.resolve("ENT-000").isFound());
        assertFalse(registry.resolve("ENT-087").isFound());
        assertFalse(registry.resolve("ENT-999").isFound());
    }

    @Test
    void everyRegisteredEntityCarriesAConsistentTierWeightPair() {
        for (String entityId : registry.entityIds()) {
            CodedEntity entity = registry.resolve(entityId).entity().orElseThrow();
            assertEquals(entityId, entity.entityId());
            assertTrue(entity.baseWeight() > 0.0d, entityId + " base weight must be positive");
            assertTrue(entity.weightCeiling() >= entity.baseWeight(),
                    entityId + " ceiling must not be below base weight");
            assertTrue(entity.weightCeiling() <= 8.0d, entityId + " ceiling must respect the T3 maximum");
        }
    }

    @Test
    void t1EntitiesNeverExceedTheHardCeiling() {
        for (String entityId : registry.entityIds()) {
            CodedEntity entity = registry.resolve(entityId).entity().orElseThrow();
            if (entity.tier() == Tier.T1) {
                assertTrue(entity.weightCeiling() <= 1.5d, entityId + " T1 ceiling must be <= 1.5");
            }
        }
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
