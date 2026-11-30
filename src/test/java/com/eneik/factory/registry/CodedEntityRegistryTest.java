package com.eneik.factory.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;

class CodedEntityRegistryTest {

    private static List<CodedEntity> fullCatalogue() {
        List<CodedEntity> entities = new ArrayList<>();
        for (int i = 1; i <= CodedEntityRegistryLoader.EXPECTED_ENTITY_COUNT; i++) {
            String id = String.format("ENT-%03d", i);
            Tier tier = i % 3 == 0 ? Tier.T3 : (i % 3 == 1 ? Tier.T2 : Tier.T1);
            entities.add(new CodedEntity(id, "SLOT-" + String.format("%02d", i % 13), tier,
                    tier.baseWeight(), tier.baseWeight()));
        }
        return entities;
    }

    @Test
    void resolvesKnownCodedIdToSlotTierAndWeights() {
        CodedEntityRegistry registry = CodedEntityRegistryLoader.load(fullCatalogue());

        EntityResolution resolution = registry.resolve("ENT-042");

        assertTrue(resolution.isFound());
        assertEquals("ENT-042", resolution.codedId());
        assertNotNull(resolution.slot());
        assertNotNull(resolution.tier());
        assertEquals(resolution.tier().baseWeight(), resolution.baseWeight(), 1e-9);
        assertEquals(resolution.tier().baseWeight(), resolution.effectiveWeight(), 1e-9);
    }

    @Test
    void unknownCodedIdReturnsNotFoundWithoutException() {
        CodedEntityRegistry registry = CodedEntityRegistryLoader.load(fullCatalogue());

        EntityResolution resolution = registry.resolve("ENT-999");

        assertFalse(resolution.isFound());
        assertEquals("ENT-999", resolution.requestedCodedId());
        assertNull(resolution.codedId());
        assertNull(resolution.slot());
        assertNull(resolution.tier());
        assertTrue(resolution.entity().isEmpty());
    }

    @Test
    void nullCodedIdReturnsNotFoundWithoutException() {
        CodedEntityRegistry registry = CodedEntityRegistryLoader.load(fullCatalogue());

        EntityResolution resolution = registry.resolve(null);

        assertFalse(resolution.isFound());
        assertNull(resolution.requestedCodedId());
    }

    @Test
    void enumeratesExactlyEnt001ToEnt086() {
        CodedEntityRegistry registry = CodedEntityRegistryLoader.load(fullCatalogue());

        Set<String> ids = registry.codedIds();

        assertEquals(CodedEntityRegistryLoader.EXPECTED_ENTITY_COUNT, ids.size());
        assertEquals(CodedEntityRegistryLoader.expectedCodedIds(), ids);
        assertTrue(ids.contains("ENT-001"));
        assertTrue(ids.contains("ENT-086"));
    }

    @Test
    void loaderRejectsIncompleteCatalogue() {
        List<CodedEntity> partial = fullCatalogue();
        partial.remove(partial.size() - 1);

        assertThrows(IllegalStateException.class, () -> CodedEntityRegistryLoader.load(partial));
    }

    @Test
    void loaderRejectsDuplicateCodedId() {
        List<CodedEntity> duplicated = fullCatalogue();
        duplicated.add(new CodedEntity("ENT-001", "SLOT-00", Tier.T1, 1.0d, 1.0d));

        assertThrows(IllegalArgumentException.class, () -> CodedEntityRegistryLoader.load(duplicated));
    }

    @Test
    void concurrentReadsReturnIdenticalImmutableResults() throws Exception {
        CodedEntityRegistry registry = CodedEntityRegistryLoader.load(fullCatalogue());
        ExecutorService pool = Executors.newFixedThreadPool(4);
        try {
            Callable<EntityResolution> read = () -> registry.resolve("ENT-042");
            List<Future<EntityResolution>> futures = new ArrayList<>();
            for (int i = 0; i < 8; i++) {
                futures.add(pool.submit(read));
            }
            EntityResolution first = futures.get(0).get();
            for (Future<EntityResolution> future : futures) {
                EntityResolution other = future.get();
                assertEquals(first.codedId(), other.codedId());
                assertEquals(first.slot(), other.slot());
                assertEquals(first.tier(), other.tier());
                assertEquals(first.baseWeight(), other.baseWeight(), 1e-9);
                assertEquals(first.effectiveWeight(), other.effectiveWeight(), 1e-9);
            }
        } finally {
            pool.shutdownNow();
        }
    }
}
