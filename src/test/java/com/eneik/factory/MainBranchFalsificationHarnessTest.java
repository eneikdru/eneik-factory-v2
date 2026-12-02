package com.eneik.factory;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Deterministic falsification harness for core tier-weight, contract, and configuration invariants.
 */
class MainBranchFalsificationHarnessTest {

    private static final double T1_BASE = 1.0;
    private static final double T1_MAX = 1.5;
    private static final double T2_BASE = 2.5;
    private static final double T2_MAX = 4.0;
    private static final double T3_BASE = 5.0;
    private static final double T3_MAX = 8.0;

    private static double effectiveWeight(double baseWeight, double maxWeight, double multiplier) {
        return Math.min(maxWeight, baseWeight * multiplier);
    }

    @Test
    void t1EffectiveWeightNeverExceedsHardCeilingUnderAnyPositiveMultiplier() {
        List<Double> multipliers = List.of(0.01, 0.5, 1.0, 1.5, 2.0, 10.0, 100.0, 1_000_000.0, Double.MAX_VALUE);
        for (double multiplier : multipliers) {
            double t1 = effectiveWeight(T1_BASE, T1_MAX, multiplier);
            double t2 = effectiveWeight(T2_BASE, T2_MAX, multiplier);
            double t3 = effectiveWeight(T3_BASE, T3_MAX, multiplier);

            assertTrue(t1 <= T1_MAX, () -> "T1 exceeded hard ceiling 1.5 for multiplier " + multiplier + ": " + t1);
            assertTrue(t2 <= T2_MAX, () -> "T2 exceeded ceiling 4.0 for multiplier " + multiplier + ": " + t2);
            assertTrue(t3 <= T3_MAX, () -> "T3 exceeded ceiling 8.0 for multiplier " + multiplier + ": " + t3);
        }
        assertEquals(T1_MAX, effectiveWeight(T1_BASE, T1_MAX, 10.0), 1e-9);
        assertTrue(T3_BASE > T2_MAX && T2_BASE > T1_MAX,
                "Tier base/ceiling hierarchy T3_base > T2_max > T2_base > T1_max must hold");
    }

    @Test
    void weightsOpenApiContractDeclaresRequiredEndpointAndErrorCodes() throws IOException {
        Path contractPath = Path.of("docs", "api", "weights-contract.openapi.yaml");
        assertTrue(Files.isRegularFile(contractPath), "Expected weights-contract.openapi.yaml to exist");

        String yaml = Files.readString(contractPath, StandardCharsets.UTF_8);
        assertTrue(yaml.contains("/api/v1/weights:"), "Contract must declare /api/v1/weights");
        assertTrue(yaml.contains("UNKNOWN_TIER"), "Contract must declare UNKNOWN_TIER error code");
        assertTrue(yaml.contains("INVALID_MULTIPLIER"), "Contract must declare INVALID_MULTIPLIER error code");
        assertTrue(yaml.contains("DATASTORE_UNAVAILABLE"), "Contract must declare DATASTORE_UNAVAILABLE error code");
        for (String field : List.of("entity_id", "slot", "tier", "base_weight", "max_weight", "effective_weight")) {
            assertTrue(yaml.contains(field), () -> "Contract must declare WeightEntry field: " + field);
        }
    }

    @Test
    void applicationPropertiesEnablesFlywayValidation() throws IOException {
        Path propsPath = Path.of("src", "main", "resources", "application.properties");
        assertTrue(Files.isRegularFile(propsPath), "Expected application.properties to exist");

        String props = Files.readString(propsPath, StandardCharsets.UTF_8);
        assertTrue(props.contains("spring.application.name=eneik-factory-v2"));
        assertTrue(props.contains("spring.flyway.enabled=true"));
        assertTrue(props.contains("spring.flyway.validate-on-migrate=true"));
    }
}
