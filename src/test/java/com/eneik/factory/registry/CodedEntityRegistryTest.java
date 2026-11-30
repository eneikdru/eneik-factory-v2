package com.eneik.factory.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;

class CodedEntityRegistryTest {

    private final CodedEntityRegistry registry = CodedEntityRegistry.canonical();

    @Test
    void resolvesKnownEntityWithSlotTierAndWeights() {
        EntityResolution resolution = registry.resolve("ENT-042");

        assertTrue(resolution.isFound());
        CodedEntity entity = resolution.entity().orElseThrow();
        assertEquals("ENT-042", entity.entityId());
        assertEquals("SLOT-02", entity.slotId());
        assertEquals(Tier.T2, entity.tier());
        assertEquals(2.5, entity.baseWeight(), 1e-9);
        assertEquals(2.5, entity.effectiveWeight(), 1e-9);
    }

    @Test
    void unknownIdReturnsNotFoundWithoutException() {
        EntityResolution resolution = registry.resolve("ENT-999");

        assertFalse(resolution.isFound());
        assertTrue(resolution.entity().isEmpty());
        assertEquals("ENT-999", resolution.requestedId());
    }

    @Test
    void nullIdReturnsNotFoundWithoutException() {
        EntityResolution resolution = registry.resolve(null);

        assertFalse(resolution.isFound());
    }

    @Test
    void enumeratesExactlyEnt001ToEnt086() {
        Set<String> expected = new HashSet<>();
        for (int i = 1; i <= 86; i++) {
            expected.add(String.format("ENT-%03d", i));
        }

        assertEquals(expected, new HashSet<>(registry.resolvableIds()));
        assertEquals(86, registry.size());
    }

    @Test
    void concurrentReadsReturnIdenticalImmutableResults() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(4);
        try {
            Callable<CodedEntity> read = () -> registry.resolve("ENT-042").entity().orElseThrow();
            Future<CodedEntity> first = pool.submit(read);
            Future<CodedEntity> second = pool.submit(read);

            CodedEntity a = first.get();
            CodedEntity b = second.get();

            assertNotNull(a);
            assertEquals(a, b);
            assertSame(a, b);
        } finally {
            pool.shutdownNow();
        }
    }
}
