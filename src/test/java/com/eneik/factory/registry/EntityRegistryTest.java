package com.eneik.factory.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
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

class EntityRegistryTest {

    private final EntityRegistry registry = new EntityRegistry();

    @Test
    void resolvesKnownCodedEntityWithSlotTierAndWeights() {
        Resolution resolution = registry.resolve("ENT-042");

        assertTrue(resolution.isFound());
        CodedEntity entity = resolution.entity().orElseThrow();
        assertEquals("ENT-042", entity.code());
        assertEquals("SLOT-02", entity.slot());
        assertEquals(Tier.T2, entity.tier());
        assertEquals(2.5, entity.baseWeight(), 1e-9);
        assertEquals(2.5, entity.effectiveWeight(), 1e-9);
    }

    @Test
    void codedEntityExposesNoNameField() {
        CodedEntity entity = registry.resolve("ENT-042").entity().orElseThrow();

        for (var field : CodedEntity.class.getDeclaredFields()) {
            String name = field.getName().toLowerCase();
            assertFalse(name.contains("name"), "CodedEntity must not expose a name field: " + field.getName());
            assertFalse(name.contains("person"), "CodedEntity must not expose a person field: " + field.getName());
        }
        assertNotNull(entity.toString());
    }

    @Test
    void unknownCodedIdReturnsNotFoundInsteadOfThrowing() {
        Resolution resolution = registry.resolve("ENT-999");

        assertFalse(resolution.isFound());
        assertTrue(resolution.entity().isEmpty());
        assertEquals("ENT-999", resolution.requestedCode());
    }

    @Test
    void nullCodedIdReturnsNotFoundInsteadOfNullDereference() {
        Resolution resolution = registry.resolve(null);

        assertFalse(resolution.isFound());
        assertTrue(resolution.entity().isEmpty());
    }

    @Test
    void enumeratedCodesEqualEnt001ThroughEnt086Exactly() {
        Set<String> expected = new TreeSet<>();
        for (int i = 1; i <= 86; i++) {
            expected.add(String.format("ENT-%03d", i));
        }

        assertEquals(expected, registry.codes());
        assertEquals(86, registry.size());
    }

    @Test
    void everyResolvableCodeResolvesToItself() {
        for (String code : registry.codes()) {
            Resolution resolution = registry.resolve(code);
            assertTrue(resolution.isFound(), "expected resolvable: " + code);
            assertEquals(code, resolution.entity().orElseThrow().code());
        }
    }

    @Test
    void tierCeilingsAreEnforced() {
        assertEquals(1.5, Tier.T1.clamp(99.0), 1e-9);
        assertEquals(4.0, Tier.T2.clamp(99.0), 1e-9);
        assertEquals(8.0, Tier.T3.clamp(99.0), 1e-9);
        assertEquals(0.0, Tier.T3.clamp(-1.0), 1e-9);
    }

    @Test
    void concurrentReadsOfSameEntityReturnIdenticalResults() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(8);
        try {
            List<Callable<CodedEntity>> tasks = new ArrayList<>();
            for (int i = 0; i < 32; i++) {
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
