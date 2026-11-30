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
    void tierOneNeverExceedsHardCeilingUnderAnyRuntimeMultiplier() {
        // Falsification: T1 has a hard ceiling of 1.5 regardless of runtime multiplier.
        double[] multipliers = {0.0, 0.5, 1.0, 1.5, 2.0, 3.0, 10.0, 1000.0};
        for (String id : registry.entityIds()) {
            CodedEntity entity = registry.resolve(id).entity().orElseThrow();
            if (entity.tier() != Tier.T1) {
                continue;
            }
            for (double multiplier : multipliers) {
                double effective = Math.min(entity.weightCeiling(), entity.baseWeight() * multiplier);
                assertTrue(effective <= 1.5 + 1e-9,
                        "T1 entity " + id + " exceeded 1.5 at multiplier " + multiplier);
            }
        }
    }

    @Test
    void tierOrderingIsStrictlyT3ThenT2ThenT1() {
        double t3Base = 0.0;
        double t2Base = 0.0;
        double t1Base = 0.0;
        for (String id : registry.entityIds()) {
            CodedEntity entity = registry.resolve(id).entity().orElseThrow();
            switch (entity.tier()) {
                case T3 -> t3Base = Math.max(t3Base, entity.baseWeight());
                case T2 -> t2Base = Math.max(t2Base, entity.baseWeight());
                case T1 -> t1Base = Math.max(t1Base, entity.baseWeight());
            }
        }
        assertTrue(t3Base > t2Base, "T3 base weight must exceed T2");
        assertTrue(t2Base > t1Base, "T2 base weight must exceed T1");
    }

    @Test
    void malformedCodedIdsAreRejectedWithoutThrowing() {
        String[] malformed = {"", " ", "ENT-", "ENT-1", "ENT-0001", "ent-042", "ENT-042 ", "ENT-042x"};
        for (String candidate : malformed) {
            assertFalse(registry.resolve(candidate).isFound(),
                    "Malformed id should not resolve: '" + candidate + "'");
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
