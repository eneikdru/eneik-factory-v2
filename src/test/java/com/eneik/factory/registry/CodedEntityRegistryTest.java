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
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

class CodedEntityRegistryTest {

    private final CodedEntityRegistry registry = CodedEntityRegistry.canonical();

    @Test
    void resolvesKnownCodedIdWithSlotTierAndWeights() {
        EntityResolution resolution = registry.resolve("ENT-042");

        assertTrue(resolution.isFound());
        CodedEntity entity = resolution.entity().orElseThrow();
        assertEquals("ENT-042", entity.id());
        assertEquals("SLOT-01", entity.slot());
        assertEquals(Tier.T3, entity.tier());
        assertEquals(5.0, entity.baseWeight(), 0.0);
        assertEquals(8.0, entity.weightCeiling(), 0.0);
    }

    @Test
    void recordExposesNoRealNameField() {
        List<String> fieldNames = new ArrayList<>();
        for (java.lang.reflect.Field field : CodedEntity.class.getDeclaredFields()) {
            fieldNames.add(field.getName().toLowerCase());
        }
        assertFalse(fieldNames.contains("name"), "CodedEntity must not carry a name field");
        assertFalse(fieldNames.contains("realname"), "CodedEntity must not carry a real name field");
        assertFalse(fieldNames.contains("personalname"), "CodedEntity must not carry a personal name field");
    }

    @Test
    void unknownCodedIdReturnsNotFoundWithoutException() {
        EntityResolution resolution = registry.resolve("ENT-999");

        assertFalse(resolution.isFound());
        assertTrue(resolution.entity().isEmpty());
    }

    @Test
    void nullCodedIdReturnsNotFoundWithoutException() {
        EntityResolution resolution = registry.resolve(null);

        assertFalse(resolution.isFound());
        assertTrue(resolution.entity().isEmpty());
    }

    @Test
    void resolvableIdsEqualEnt001ThroughEnt086Exactly() {
        Set<String> expected = new TreeSet<>();
        for (int i = 1; i <= 86; i++) {
            expected.add(String.format("ENT-%03d", i));
        }

        assertEquals(expected, registry.resolvableIds());
        assertEquals(86, registry.size());
    }

    @Test
    void everyEntityHasSlotInRangeAndTierWeightsMatchTier() {
        for (String id : registry.resolvableIds()) {
            CodedEntity entity = registry.resolve(id).entity().orElseThrow();
            assertTrue(entity.slot().matches("SLOT-0[0-9]|SLOT-1[0-2]"), "slot out of range: " + entity.slot());
            assertEquals(entity.tier().baseWeight(), entity.baseWeight(), 0.0);
            assertEquals(entity.tier().weightCeiling(), entity.weightCeiling(), 0.0);
        }
    }

    @Test
    void concurrentReadsOfSameEntityReturnIdenticalResults() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(8);
        try {
            List<Callable<CodedEntity>> tasks = new ArrayList<>();
            for (int i = 0; i < 64; i++) {
                tasks.add(() -> registry.resolve("ENT-042").entity().orElseThrow());
            }
            List<Future<CodedEntity>> futures = pool.invokeAll(tasks);
            CodedEntity first = futures.get(0).get(5, TimeUnit.SECONDS);
            for (Future<CodedEntity> future : futures) {
                assertEquals(first, future.get(5, TimeUnit.SECONDS));
            }
        } finally {
            pool.shutdownNow();
        }
    }
}
