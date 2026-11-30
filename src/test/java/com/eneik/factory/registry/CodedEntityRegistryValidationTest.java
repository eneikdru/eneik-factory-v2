package com.eneik.factory.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Set;
import java.util.TreeSet;
import org.junit.jupiter.api.Test;

/**
 * Falsification tests for the registry's code validation (BARCAN-TAG-06).
 *
 * <p>These tests actively try to break the resolver: malformed codes, codes
 * outside the canonical range, and codes that only look valid must all be
 * rejected, while the canonical ENT-001..ENT-086 set must resolve.
 */
class CodedEntityRegistryValidationTest {

    private final CodedEntityRegistry registry = CodedEntityRegistry.canonical();

    @Test
    void canonicalRangeResolvesEveryCode() {
        for (int i = 1; i <= CodedEntityRegistry.ENTITY_COUNT; i++) {
            String code = String.format("ENT-%03d", i);
            EntityResolution resolution = registry.resolve(code);
            assertTrue(resolution.isFound(), "expected " + code + " to resolve");
            assertEquals(code, resolution.entity().orElseThrow().entityId());
        }
    }

    @Test
    void malformedCodesAreRejected() {
        String[] malformed = {
            "",
            "ENT-",
            "ENT-1",
            "ENT-0001",
            "ENT-087",
            "ENT-999",
            "ent-001",
            "ENT-001 ",
            " ENT-001",
            "ENT_001",
            "ENT-abc",
            "ENT-001\n",
            "not-a-coded-id",
        };
        for (String code : malformed) {
            assertFalse(registry.resolve(code).isFound(), "expected rejection of: " + code);
        }
    }

    @Test
    void nullCodeIsRejectedWithoutException() {
        assertFalse(registry.resolve(null).isFound());
    }

    @Test
    void entityIdsMatchCanonicalSetExactly() {
        Set<String> expected = new TreeSet<>();
        for (int i = 1; i <= CodedEntityRegistry.ENTITY_COUNT; i++) {
            expected.add(String.format("ENT-%03d", i));
        }
        assertEquals(expected, registry.entityIds());
    }
}
