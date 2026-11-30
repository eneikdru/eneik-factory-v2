package com.eneik.registry.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.eneik.registry.domain.CodedEntity;
import com.eneik.registry.domain.ResolutionResult;
import com.eneik.registry.domain.Tier;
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

    private final CodedEntityRegistry registry = new CodedEntityRegistry();

    @Test
    void resolvesKnownCodedIdWithSlotTierAndWeights() {
        ResolutionResult result = registry.resolve("ENT-042");
        assertTrue(result.isFound());
        CodedEntity entity = result.entity().orElseThrow();
        assertEquals("ENT-042", entity.entityId());
        assertEquals("SLOT-02", entity.slotId());
        assertEquals(Tier.T3, entity.tier());
        assertEquals(5.0d, entity.baseWeight(), 0.0d);
        assertEquals(8.0d, entity.ceilingWeight(), 0.0d);
    }

    @Test
    void unknownCodedIdYieldsNotFoundWithoutException() {
        ResolutionResult result = registry.resolve("ENT-999");
        assertFalse(result.isFound());
        assertTrue(result.entity().isEmpty());
        assertEquals("ENT-999", result.requestedId());
    }

    @Test
    void nullCodedIdYieldsNotFoundWithoutNullDereference() {
        ResolutionResult result = registry.resolve(null);
        assertFalse(result.isFound());
        assertTrue(result.entity().isEmpty());
    }

    @Test
    void resolvableIdsEqualEnt001ThroughEnt086() {
        Set<String> expected = new TreeSet<>();
        for (int i = 1; i <= 86; i++) {
            expected.add(String.format("ENT-%03d", i));
        }
        assertEquals(expected, new TreeSet<>(registry.resolvableIds()));
        assertEquals(86, registry.resolvableIds().size());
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
            CodedEntity first = futures.get(0).get();
            for (Future<CodedEntity> future : futures) {
                assertEquals(first, future.get());
            }
        } finally {
            pool.shutdownNow();
        }
    }
}
