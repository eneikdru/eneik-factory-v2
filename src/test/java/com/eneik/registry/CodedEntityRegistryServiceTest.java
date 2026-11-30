package com.eneik.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

class CodedEntityRegistryServiceTest {

    private static CodedEntityRegistryService fullRegistry() {
        List<CodedEntityResolution> resolutions = new ArrayList<>();
        for (int i = 1; i <= 86; i++) {
            String codedId = String.format("ENT-%03d", i);
            String slot = String.format("SLOT-%02d", (i - 1) % 13);
            Tier tier = Tier.values()[(i - 1) % Tier.values().length];
            resolutions.add(new CodedEntityResolution(
                    codedId, slot, tier, tier.baseWeight(), tier.baseWeight()));
        }
        return CodedEntityRegistryService.of(resolutions);
    }

    @Test
    void resolvesKnownCodedIdToSlotTierAndWeights() {
        CodedEntityRegistryService registry = fullRegistry();

        Optional<CodedEntityResolution> resolved = registry.resolve("ENT-042");

        assertTrue(resolved.isPresent());
        CodedEntityResolution entity = resolved.get();
        assertEquals("ENT-042", entity.codedId());
        assertEquals("SLOT-02", entity.slot());
        assertEquals(Tier.T2, entity.tier());
        assertEquals(2.5, entity.baseWeight(), 1e-9);
        assertEquals(2.5, entity.effectiveWeight(), 1e-9);
    }

    @Test
    void unknownCodedIdYieldsNotFoundInsteadOfException() {
        CodedEntityRegistryService registry = fullRegistry();

        assertFalse(registry.resolve("ENT-999").isPresent());
        assertFalse(registry.resolve("not-a-coded-id").isPresent());
        assertFalse(registry.resolve(null).isPresent());
    }

    @Test
    void enumeratesExactlyEnt001ThroughEnt086() {
        CodedEntityRegistryService registry = fullRegistry();

        Set<String> ids = registry.codedIds();

        assertEquals(86, ids.size());
        for (int i = 1; i <= 86; i++) {
            assertTrue(ids.contains(String.format("ENT-%03d", i)),
                    "missing " + String.format("ENT-%03d", i));
        }
        assertFalse(ids.contains("ENT-000"));
        assertFalse(ids.contains("ENT-087"));
    }

    @Test
    void concurrentReadsOfSameEntityReturnIdenticalResults() throws Exception {
        CodedEntityRegistryService registry = fullRegistry();
        CodedEntityResolution expected = registry.resolve("ENT-042").orElseThrow();

        ExecutorService pool = Executors.newFixedThreadPool(4);
        try {
            List<Callable<CodedEntityResolution>> tasks = new ArrayList<>();
            for (int i = 0; i < 16; i++) {
                tasks.add(() -> registry.resolve("ENT-042").orElseThrow());
            }
            List<Future<CodedEntityResolution>> futures = pool.invokeAll(tasks);
            for (Future<CodedEntityResolution> future : futures) {
                assertEquals(expected, future.get(5, TimeUnit.SECONDS));
            }
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void duplicateCodedIdIsRejected() {
        CodedEntityResolution a = new CodedEntityResolution("ENT-001", "SLOT-00", Tier.T1, 1.0, 1.0);
        CodedEntityResolution b = new CodedEntityResolution("ENT-001", "SLOT-01", Tier.T3, 5.0, 5.0);

        assertThrows(IllegalArgumentException.class,
                () -> CodedEntityRegistryService.of(List.of(a, b)));
    }
}
