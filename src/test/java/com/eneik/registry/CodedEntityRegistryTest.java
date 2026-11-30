package com.eneik.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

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
    void resolvesKnownEntityWithSlotTierAndWeights() {
        RegistryLookup lookup = registry.lookup("ENT-042");
        assertTrue(lookup.isFound());
        CodedEntity entity = lookup.entity().orElseThrow();
        assertEquals("ENT-042", entity.entityId());
        assertNotNull(entity.slotId());
        assertTrue(entity.slotId().startsWith("SLOT-"));
        assertNotNull(entity.tier());
        assertEquals(entity.tier().baseWeight(), entity.baseWeight(), 0.0);
        assertEquals(entity.tier().ceiling(), entity.weightCeiling(), 0.0);
        assertTrue(entity.effectiveWeight() <= entity.weightCeiling());
    }

    @Test
    void unknownIdReturnsNotFoundInsteadOfThrowing() {
        RegistryLookup lookup = registry.lookup("ENT-999");
        assertFalse(lookup.isFound());
        assertTrue(lookup.entity().isEmpty());
        assertEquals("ENT-999", lookup.requestedId());
    }

    @Test
    void nullIdReturnsNotFound() {
        RegistryLookup lookup = registry.lookup(null);
        assertFalse(lookup.isFound());
        assertTrue(lookup.entity().isEmpty());
    }

    @Test
    void enumeratesExactlyEnt001ToEnt086() {
        Set<String> expected = new TreeSet<>();
        for (int i = 1; i <= 86; i++) {
            expected.add(String.format("ENT-%03d", i));
        }
        assertEquals(expected, registry.allIds());
        assertEquals(86, registry.size());
    }

    @Test
    void tierOrderingRespectsCeilings() {
        assertTrue(Tier.T3.baseWeight() > Tier.T2.baseWeight());
        assertTrue(Tier.T2.baseWeight() > Tier.T1.baseWeight());
        assertEquals(8.0, Tier.T3.ceiling(), 0.0);
        assertEquals(4.0, Tier.T2.ceiling(), 0.0);
        assertEquals(1.5, Tier.T1.ceiling(), 0.0);
    }

    @Test
    void concurrentReadsReturnIdenticalImmutableResults() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(4);
        try {
            Callable<CodedEntity> read = () -> registry.lookup("ENT-042").entity().orElseThrow();
            Future<CodedEntity> a = pool.submit(read);
            Future<CodedEntity> b = pool.submit(read);
            CodedEntity first = a.get(5, TimeUnit.SECONDS);
            CodedEntity second = b.get(5, TimeUnit.SECONDS);
            assertSame(first, second);
            assertEquals(first, second);
        } finally {
            pool.shutdownNow();
        }
    }
}
