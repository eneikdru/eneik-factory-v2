package com.eneik.factory.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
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
import java.util.concurrent.TimeUnit;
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
    void codedEntityExposesNoNameField() {
        List<String> accessors = new ArrayList<>();
        for (var method : CodedEntity.class.getDeclaredMethods()) {
            if (method.getParameterCount() == 0 && !method.isSynthetic()) {
                accessors.add(method.getName().toLowerCase());
            }
        }
        for (String accessor : accessors) {
            assertFalse(accessor.contains("name"), "unexpected name accessor: " + accessor);
        }
    }

    @Test
    void unknownCodedIdReturnsNotFoundInsteadOfThrowing() {
        EntityResolution resolution = registry.resolve("ENT-999");

        assertNotNull(resolution);
        assertFalse(resolution.isFound());
        assertTrue(resolution.entity().isEmpty());
        assertEquals("ENT-999", resolution.requestedId());
    }

    @Test
    void nullCodedIdReturnsNotFoundInsteadOfNullDereference() {
        EntityResolution resolution = registry.resolve(null);

        assertNotNull(resolution);
        assertFalse(resolution.isFound());
    }

    @Test
    void enumeratesExactlyEnt001ThroughEnt086() {
        Set<String> expected = new TreeSet<>();
        for (int n = 1; n <= 86; n++) {
            expected.add(String.format("ENT-%03d", n));
        }

        assertEquals(expected, registry.resolvableIds());
        assertEquals(86, registry.size());
    }

    @Test
    void concurrentReadsReturnIdenticalImmutableResults() throws Exception {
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

    @Test
    void duplicateCodedIdsAreRejected() {
        CodedEntity entity = new CodedEntity("ENT-001", "SLOT-00", Tier.T3, 5.0, 8.0);
        List<CodedEntity> duplicates = List.of(entity, entity);

        assertThrows(IllegalArgumentException.class, () -> new CodedEntityRegistry(duplicates));
    }

    @Test
    void baseWeightMustNotExceedCeiling() {
        assertThrows(IllegalArgumentException.class,
                () -> new CodedEntity("ENT-001", "SLOT-00", Tier.T1, 2.0, 1.5));
    }
}
