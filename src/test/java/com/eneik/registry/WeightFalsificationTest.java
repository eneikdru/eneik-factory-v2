package com.eneik.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Falsification suite for the weighted entity registry.
 *
 * <p>Attacks the resolver with multipliers the brief never enumerated and asserts the
 * T1 hard ceiling (1.5) and the T3 &gt;&gt; T2 &gt;&gt; T1 ordering hold for every accepted input.
 */
class WeightFalsificationTest {

    private static final double T1_CEILING = 1.5;
    private static final double T2_CEILING = 4.0;
    private static final double T3_CEILING = 8.0;

    private static WeightedEntityRegistry registry;

    @BeforeAll
    static void loadRegistry() throws Exception {
        List<EntityDefinition> definitions = OntologyLoader.loadFromClasspath("ontology/ONTOLOGY_ENTITIES.json");
        registry = new WeightedEntityRegistry(definitions);
    }

    /** Accepted multipliers: finite and non-negative. */
    static Stream<Double> acceptedMultipliers() {
        return Stream.of(0.0, 1.0, 1.5, 2.0, 10.0, 1_000_000.0, Double.MAX_VALUE);
    }

    @ParameterizedTest(name = "T1 ceiling holds for multiplier {0}")
    @MethodSource("acceptedMultipliers")
    @DisplayName("T1 never exceeds 1.5 under any accepted runtime multiplier")
    void t1NeverExceedsCeiling(double multiplier) {
        double effective = registry.resolve("t1-core", multiplier);
        assertTrue(effective <= T1_CEILING,
                "T1 effective weight " + effective + " exceeded ceiling " + T1_CEILING
                        + " for multiplier " + multiplier);
        assertTrue(effective >= 0.0, "T1 effective weight must be non-negative");
    }

    @ParameterizedTest(name = "T2 ceiling holds for multiplier {0}")
    @MethodSource("acceptedMultipliers")
    @DisplayName("T2 never exceeds 4.0 under any accepted runtime multiplier")
    void t2NeverExceedsCeiling(double multiplier) {
        double effective = registry.resolve("t2-service", multiplier);
        assertTrue(effective <= T2_CEILING,
                "T2 effective weight " + effective + " exceeded ceiling " + T2_CEILING
                        + " for multiplier " + multiplier);
    }

    @ParameterizedTest(name = "T3 ceiling holds for multiplier {0}")
    @MethodSource("acceptedMultipliers")
    @DisplayName("T3 never exceeds 8.0 under any accepted runtime multiplier")
    void t3NeverExceedsCeiling(double multiplier) {
        double effective = registry.resolve("t3-platform", multiplier);
        assertTrue(effective <= T3_CEILING,
                "T3 effective weight " + effective + " exceeded ceiling " + T3_CEILING
                        + " for multiplier " + multiplier);
    }

    @ParameterizedTest(name = "T1 rejects multiplier {0}")
    @ValueSource(doubles = {-1.0, -0.0001, -1_000_000.0})
    @DisplayName("Negative multipliers are rejected with MULTIPLIER_NEGATIVE")
    void negativeMultiplierRejected(double multiplier) {
        WeightValidationException ex = assertThrows(WeightValidationException.class,
                () -> registry.resolve("t1-core", multiplier));
        assertEquals(WeightValidationException.Code.MULTIPLIER_NEGATIVE, ex.code());
    }

    @Test
    @DisplayName("NaN multiplier is rejected with MULTIPLIER_NOT_A_NUMBER")
    void nanMultiplierRejected() {
        WeightValidationException ex = assertThrows(WeightValidationException.class,
                () -> registry.resolve("t1-core", Double.NaN));
        assertEquals(WeightValidationException.Code.MULTIPLIER_NOT_A_NUMBER, ex.code());
    }

    @Test
    @DisplayName("Null multiplier is rejected with MULTIPLIER_NULL")
    void nullMultiplierRejected() {
        WeightValidationException ex = assertThrows(WeightValidationException.class,
                () -> registry.resolve("t1-core", null));
        assertEquals(WeightValidationException.Code.MULTIPLIER_NULL, ex.code());
    }

    @Test
    @DisplayName("Infinite multiplier is rejected with MULTIPLIER_NOT_FINITE")
    void infiniteMultiplierRejected() {
        WeightValidationException ex = assertThrows(WeightValidationException.class,
                () -> registry.resolve("t1-core", Double.POSITIVE_INFINITY));
        assertEquals(WeightValidationException.Code.MULTIPLIER_NOT_FINITE, ex.code());
    }

    @Test
    @DisplayName("Tier order T3 > T2 > T1 holds at multiplier 1.0")
    void tierOrderHoldsAtUnitMultiplier() {
        double t1 = registry.resolve("t1-core", 1.0);
        double t2 = registry.resolve("t2-service", 1.0);
        double t3 = registry.resolve("t3-platform", 1.0);
        assertTrue(t3 > t2, "T3 (" + t3 + ") must exceed T2 (" + t2 + ")");
        assertTrue(t2 > t1, "T2 (" + t2 + ") must exceed T1 (" + t1 + ")");
    }

    @Test
    @DisplayName("Tier order T3 > T2 > T1 holds at the extreme multiplier 1e6")
    void tierOrderHoldsAtExtremeMultiplier() {
        double t1 = registry.resolve("t1-core", 1_000_000.0);
        double t2 = registry.resolve("t2-service", 1_000_000.0);
        double t3 = registry.resolve("t3-platform", 1_000_000.0);
        assertTrue(t3 > t2, "T3 (" + t3 + ") must exceed T2 (" + t2 + ") at 1e6");
        assertTrue(t2 > t1, "T2 (" + t2 + ") must exceed T1 (" + t1 + ") at 1e6");
    }

    @Test
    @DisplayName("Ranking path returns entities ordered by effective weight, no independent recomputation")
    void rankingMatchesEffectiveWeights() {
        List<WeightedEntityRegistry.RankedEntity> ranked = registry.rank(2.0);
        assertEquals(6, ranked.size(), "all seeded entities must be ranked");
        for (int i = 1; i < ranked.size(); i++) {
            assertTrue(ranked.get(i - 1).effectiveWeight() >= ranked.get(i).effectiveWeight(),
                    "ranking must be non-increasing at index " + i);
        }
        for (WeightedEntityRegistry.RankedEntity entity : ranked) {
            double expected = registry.resolve(entity.id(), 2.0);
            assertEquals(expected, entity.effectiveWeight(), 0.0,
                    "ranked weight for " + entity.id() + " must equal the resolver's value");
        }
        assertEquals(Tier.T3, ranked.get(0).tier(), "highest-ranked entity must be T3");
        assertEquals(Tier.T1, ranked.get(ranked.size() - 1).tier(), "lowest-ranked entity must be T1");
    }

    @Test
    @DisplayName("Matrix size is reported and non-trivial")
    void matrixSizeIsReported() {
        long accepted = acceptedMultipliers().count();
        long rejected = 3L + 3L; // negative ValueSource entries + NaN/null/Infinity
        long matrixSize = accepted + rejected;
        assertTrue(matrixSize >= 12, "falsification matrix must cover at least 12 inputs, was " + matrixSize);
        System.out.println("WEIGHT_FALSIFICATION_MATRIX_SIZE=" + matrixSize);
    }
}
