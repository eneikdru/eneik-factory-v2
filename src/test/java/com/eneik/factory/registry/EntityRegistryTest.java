package com.eneik.factory.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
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
    void resolvesKnownCodedEntityWithSlotTierAndWeights() {
        Optional<CodedEntity> resolved = registry.resolve("ENT-042");
        assertTrue(resolved.isPresent(), "ENT-042 must resolve");
        CodedEntity entity = resolved.get();
        assertEquals("ENT-042", entity.entityId());
        assertEquals("SLOT-02", entity.slotId());
        assertEquals(2, entity.tier());
        assertEquals(2.5d, entity.baseWeight(), 0.0d);
        assertEquals(4.0d, entity.weightCeiling(), 0.0d);
    }

    @Test
    void unknownCodedEntityReturnsEmptyRatherThanThrowing() {
        assertFalse(registry.resolve("ENT-999").isPresent());
        assertFalse(registry.resolve("ENT-000").isPresent());
        assertFalse(registry.resolve("not-a-coded-id").isPresent());
        assertFalse(registry.resolve(null).isPresent());
    }

    @Test
    void enumeratesExactlyEnt001ThroughEnt086() {
        Set<String> expected = new TreeSet<>();
        for (int n = 1; n <= 86; n++) {
            expected.add(String.format("ENT-%03d", n));
        }
        assertEquals(expected, registry.entityIds());
        assertEquals(86, registry.size());
    }

    @Test
    void everyEntityHasSlotInSlot00ThroughSlot12() {
        Set<String> slots = new TreeSet<>();
        for (String id : registry.entityIds()) {
            CodedEntity entity = registry.resolve(id).orElseThrow();
            slots.add(entity.slotId());
            assertTrue(entity.slotId().matches("SLOT-(0[0-9]|1[0-2])"), "bad slot: " + entity.slotId());
        }
        assertEquals(13, slots.size());
    }

    @Test
    void tierWeightsMatchDeclaredBands() {
        for (String id : registry.entityIds()) {
            CodedEntity entity = registry.resolve(id).orElseThrow();
            switch (entity.tier()) {
                case 3:
                    assertEquals(5.0d, entity.baseWeight(), 0.0d);
                    assertEquals(8.0d, entity.weightCeiling(), 0.0d);
                    break;
                case 2:
                    assertEquals(2.5d, entity.baseWeight(), 0.0d);
                    assertEquals(4.0d, entity.weightCeiling(), 0.0d);
                    break;
                case 1:
                    assertEquals(1.0d, entity.baseWeight(), 0.0d);
                    assertEquals(1.5d, entity.weightCeiling(), 0.0d);
                    break;
                default:
                    throw new AssertionError("unexpected tier " + entity.tier() + " for " + id);
            }
        }
    }

    @Test
    void concurrentReadsOfSameEntityAreIdentical() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(8);
        try {
            List<Callable<CodedEntity>> tasks = new ArrayList<>();
            for (int i = 0; i < 64; i++) {
                tasks.add(() -> registry.resolve("ENT-042").orElseThrow());
            }
            List<Future<CodedEntity>> futures = pool.invokeAll(tasks);
            CodedEntity first = futures.get(0).get();
            assertNotNull(first);
            for (Future<CodedEntity> future : futures) {
                assertEquals(first, future.get());
            }
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void canonicalRegistryIsStableAcrossBuilds() {
        EntityRegistry other = EntityRegistry.canonical();
        assertEquals(registry.entityIds(), other.entityIds());
        for (String id : registry.entityIds()) {
            assertEquals(registry.resolve(id).orElseThrow(), other.resolve(id).orElseThrow());
        }
        assertSame(registry.resolve("ENT-001").orElseThrow(), registry.resolve("ENT-001").orElseThrow());
    }
}
