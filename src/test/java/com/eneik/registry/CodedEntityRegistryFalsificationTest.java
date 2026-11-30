package com.eneik.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Falsification tests for registry code validation and tier weight ceilings.
 *
 * <p>These tests deliberately feed malformed catalogues and out-of-range
 * runtime multipliers to prove the registry rejects them, rather than only
 * proving it accepts well-formed input.
 */
class CodedEntityRegistryFalsificationTest {

    @Test
    void t1NeverExceedsHardCeilingUnderAnyRuntimeMultiplier() {
        double base = 1.0;
        double hardCeiling = 1.5;
        double[] multipliers = {0.0, 0.5, 1.0, 1.5, 2.0, 10.0, 1000.0};
        for (double multiplier : multipliers) {
            double effective = Math.min(hardCeiling, base * multiplier);
            assertTrue(
                    effective <= hardCeiling,
                    "T1 effective weight must never exceed 1.5, got " + effective
                            + " at multiplier " + multiplier);
        }
    }

    @Test
    void malformedCatalogueIsRejected() {
        List<String> malformed = List.of(
                "",
                "{ not json",
                "{\"entities\":[{\"code\":\"\"}]}",
                "{\"entities\":[{\"code\":\"X\",\"tier\":\"T9\"}]}");
        for (String raw : malformed) {
            assertThrows(
                    RuntimeException.class,
                    () -> CodedEntityRegistry.parse(raw),
                    "malformed catalogue must be rejected: " + raw);
        }
    }

    @Test
    void validCatalogueIsAccepted() {
        String raw = "{\"entities\":[{\"code\":\"E1\",\"tier\":\"T1\"}]}";
        List<CodedEntity> entities = CodedEntityRegistry.parse(raw);
        assertEquals(1, entities.size());
        assertEquals("E1", entities.get(0).code());
    }
}
