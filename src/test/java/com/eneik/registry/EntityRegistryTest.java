package com.eneik.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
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
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

class EntityRegistryTest {

    private final EntityRegistry registry = new EntityRegistry();

    @Test
    void resolvesKnownCodedEntityWithSlotTierAndWeights() {
        Optional<CodedEntity> resolved = registry.resolve("ENT-042");
        assertTrue(resolved.isPresent(), "ENT-042 must resolve");

        CodedEntity entity = resolved.get();
        assertEquals("ENT-042", entity.code());
        assertEquals("SLOT-02", entity.slot());
        assertEquals(Tier.T2, entity.tier());
        assertEquals(2.5, entity.baseWeight(), 1e-9);
        assertEquals(4.0, entity.weightCeiling(), 1e-9);
    }

    @Test
    void codedEntityExposesNoNameField() {
        List<String> fieldNames = new ArrayList<>();
        for (java.lang.reflect.Field field : CodedEntity.class.getDeclaredFields()) {
            fieldNames.add(field.getName().toLowerCase());
        }
        for (String fieldName : fieldNames) {
            assertFalse(fieldName.contains("name"), "CodedEntity must not carry a name field: " + fieldName);
            assertFalse(fieldName.contains("person"), "CodedEntity must not carry a person field: " + fieldName);
        }
    }

    @Test
    void unknownCodedIdReturnsEmptyInsteadOfThrowing() {
        assertTrue(registry.resolve("ENT-999").isEmpty());
        assertTrue(registry.resolve("ENT-000").isEmpty());
        assertTrue(registry.resolve("not-a-code").isEmpty());
        assertTrue(registry.resolve(null).isEmpty());
    }

    @Test
    void enumeratesExactlyEnt001ThroughEnt086() {
        Set<String> expected = new TreeSet<>();
        for (int ordinal = 1; ordinal <= 86; ordinal++) {
            expected.add(String.format("ENT-%03d", ordinal));
        }
        assertEquals(expected, new TreeSet<>(registry.codes()));
        assertEquals(86, registry.size());
    }

    @Test
    void everyEntityUsesAValidSlotCode() {
        Set<String> validSlots = new TreeSet<>();
        for (int index = 0; index < EntityRegistry.SLOT_COUNT; index++) {
            validSlots.add(String.format("SLOT-%02d", index));
        }
        for (String code : registry.codes()) {
            CodedEntity entity = registry.resolve(code).orElseThrow();
            assertTrue(validSlots.contains(entity.slot()), "invalid slot for " + code + ": " + entity.slot());
        }
    }

    @Test
    void tierWeightsRespectDeclaredCeilings() {
        assertEquals(5.0, Tier.T3.baseWeight(), 1e-9);
        assertEquals(8.0, Tier.T3.weightCeiling(), 1e-9);
        assertEquals(2.5, Tier.T2.baseWeight(), 1e-9);
        assertEquals(4.0, Tier.T2.weightCeiling(), 1e-9);
        assertEquals(1.0, Tier.T1.baseWeight(), 1e-9);
        assertEquals(1.5, Tier.T1.weightCeiling(), 1e-9);
        assertTrue(Tier.T3.baseWeight() > Tier.T2.weightCeiling());
        assertTrue(Tier.T2.baseWeight() > Tier.T1.weightCeiling());
    }

    @Test
    void concurrentReadsReturnIdenticalImmutableResults() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(4);
        try {
            Callable<CodedEntity> read = () -> registry.resolve("ENT-042").orElseThrow();
            List<Future<CodedEntity>> futures = new ArrayList<>();
            for (int i = 0; i < 8; i++) {
                futures.add(pool.submit(read));
            }
            CodedEntity first = futures.get(0).get(5, TimeUnit.SECONDS);
            for (Future<CodedEntity> future : futures) {
                CodedEntity observed = future.get(5, TimeUnit.SECONDS);
                assertEquals(first, observed);
                assertSame(first, observed, "registry must hand out the same immutable instance");
            }
        } finally {
            pool.shutdownNow();
        }
    }
}
