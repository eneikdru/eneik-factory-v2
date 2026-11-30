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

class EntityRegistryTest {

    private final EntityRegistry registry = EntityRegistry.canonical();

    @Test
    void resolvesCodedEntityWithSlotTierAndWeights() {
        RegistryLookupResult result = registry.lookup("ENT-042");

        assertTrue(result.isFound());
        EntityRecord record = result.record().orElseThrow();
        assertEquals("ENT-042", record.entityId());
        assertNotNull(record.slotId());
        assertTrue(record.slotId().startsWith("SLOT-"));
        assertNotNull(record.tier());
        assertEquals(record.tier().baseWeight(), record.baseWeight(), 1e-9);
        assertEquals(record.tier().baseWeight(), record.effectiveWeight(), 1e-9);
    }

    @Test
    void recordTypeExposesNoRealNameField() {
        Set<String> fieldNames = new TreeSet<>();
        for (java.lang.reflect.Field field : EntityRecord.class.getDeclaredFields()) {
            fieldNames.add(field.getName().toLowerCase(java.util.Locale.ROOT));
        }
        assertFalse(fieldNames.contains("name"));
        assertFalse(fieldNames.contains("realname"));
        assertFalse(fieldNames.contains("personalname"));
    }

    @Test
    void unknownCodedIdReturnsNotFound() {
        RegistryLookupResult result = registry.lookup("ENT-999");

        assertFalse(result.isFound());
        assertTrue(result.record().isEmpty());
        assertEquals("ENT-999", result.requestedId());
    }

    @Test
    void enumeratesExactlyEnt001ToEnt086() {
        Set<String> expected = new TreeSet<>();
        for (int index = 1; index <= 86; index++) {
            expected.add(String.format("ENT-%03d", index));
        }

        assertEquals(expected, registry.entityIds());
        assertEquals(86, registry.entityIds().size());
    }

    @Test
    void concurrentReadsReturnIdenticalResults() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(4);
        try {
            Callable<EntityRecord> read = () -> registry.lookup("ENT-042").record().orElseThrow();
            Future<EntityRecord> first = pool.submit(read);
            Future<EntityRecord> second = pool.submit(read);

            EntityRecord a = first.get(5, TimeUnit.SECONDS);
            EntityRecord b = second.get(5, TimeUnit.SECONDS);

            assertEquals(a, b);
            assertSame(a, b);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void tierCeilingsAreRigid() {
        assertEquals(8.0, Tier.T3.ceiling(), 1e-9);
        assertEquals(4.0, Tier.T2.ceiling(), 1e-9);
        assertEquals(1.5, Tier.T1.ceiling(), 1e-9);
        assertTrue(Tier.T3.baseWeight() > Tier.T2.baseWeight());
        assertTrue(Tier.T2.baseWeight() > Tier.T1.baseWeight());
    }
}
