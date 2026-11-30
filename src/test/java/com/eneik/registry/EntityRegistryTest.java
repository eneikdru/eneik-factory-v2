package com.eneik.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Field;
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

    private final EntityRegistry registry = DefaultEntityRegistryFactory.create();

    @Test
    void resolvesCodedEntityWithSlotTierAndWeights() {
        Optional<CodedEntity> resolved = registry.resolve("ENT-042");
        assertTrue(resolved.isPresent(), "ENT-042 must resolve");
        CodedEntity entity = resolved.get();
        assertEquals("ENT-042", entity.entityId());
        assertEquals("SLOT-02", entity.slotId());
        assertEquals(2, entity.tier());
        assertEquals(2.5, entity.baseWeight(), 1e-9);
        assertEquals(4.0, entity.weightCeiling(), 1e-9);
    }

    @Test
    void codedEntityExposesNoNameField() {
        for (Field field : CodedEntity.class.getDeclaredFields()) {
            String name = field.getName().toLowerCase();
            assertFalse(name.contains("name"), "CodedEntity must not expose a name field: " + field.getName());
            assertFalse(name.contains("person"), "CodedEntity must not expose a personal field: " + field.getName());
        }
    }

    @Test
    void unknownCodedIdReturnsNotFoundInsteadOfThrowing() {
        assertFalse(registry.resolve("ENT-999").isPresent());
        assertFalse(registry.resolve("not-a-code").isPresent());
        assertFalse(registry.resolve(null).isPresent());
    }

    @Test
    void enumeratesExactlyEnt001ToEnt086() {
        Set<String> expected = new TreeSet<>();
        for (int n = 1; n <= 86; n++) {
            expected.add(String.format("ENT-%03d", n));
        }
        assertEquals(expected, registry.entityIds());
        assertEquals(86, registry.size());
    }

    @Test
    void concurrentReadsReturnIdenticalImmutableResults() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(4);
        try {
            List<Callable<CodedEntity>> tasks = new ArrayList<>();
            for (int i = 0; i < 16; i++) {
                tasks.add(() -> registry.resolve("ENT-042").orElseThrow(IllegalStateException::new));
            }
            List<Future<CodedEntity>> futures = pool.invokeAll(tasks);
            CodedEntity first = futures.get(0).get();
            for (Future<CodedEntity> future : futures) {
                assertSame(first, future.get(), "concurrent readers must observe the same immutable instance");
            }
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void registrySnapshotIsUnmodifiable() {
        assertThrows(UnsupportedOperationException.class, () -> registry.entityIds().add("ENT-087"));
    }

    @Test
    void tierWeightsRespectDeclaredCeilings() {
        CodedEntity t1 = registry.resolve("ENT-001").orElseThrow(IllegalStateException::new);
        CodedEntity t2 = registry.resolve("ENT-030").orElseThrow(IllegalStateException::new);
        CodedEntity t3 = registry.resolve("ENT-086").orElseThrow(IllegalStateException::new);
        assertEquals(1, t1.tier());
        assertEquals(1.0, t1.baseWeight(), 1e-9);
        assertEquals(1.5, t1.weightCeiling(), 1e-9);
        assertEquals(2, t2.tier());
        assertEquals(2.5, t2.baseWeight(), 1e-9);
        assertEquals(4.0, t2.weightCeiling(), 1e-9);
        assertEquals(3, t3.tier());
        assertEquals(5.0, t3.baseWeight(), 1e-9);
        assertEquals(8.0, t3.weightCeiling(), 1e-9);
        assertTrue(t3.baseWeight() > t2.baseWeight());
        assertTrue(t2.baseWeight() > t1.baseWeight());
    }

    @Test
    void rejectsMismatchedRegistryKey() {
        java.util.Map<String, CodedEntity> bad = new java.util.LinkedHashMap<>();
        bad.put("ENT-001", new CodedEntity("ENT-002", "SLOT-00", 1, 1.0, 1.5));
        assertThrows(IllegalArgumentException.class, () -> new EntityRegistry(bad));
    }

    @Test
    void formatsCodedIdentifiersDeterministically() {
        assertEquals("ENT-001", EntityRegistry.formatEntityId(1));
        assertEquals("ENT-086", EntityRegistry.formatEntityId(86));
        assertEquals("SLOT-00", EntityRegistry.formatSlotId(0));
        assertEquals("SLOT-12", EntityRegistry.formatSlotId(12));
        assertThrows(IllegalArgumentException.class, () -> EntityRegistry.formatEntityId(0));
        assertThrows(IllegalArgumentException.class, () -> EntityRegistry.formatSlotId(13));
        assertNotNull(registry.resolve("ENT-001").orElse(null));
    }
}
