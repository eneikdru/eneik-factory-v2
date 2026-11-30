package com.eneik.factory.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Falsification suite for the weighted entity registry.
 *
 * Popper D008: the goal is to attack the resolver with inputs the brief never
 * enumerated, not to confirm that the happy path works.
 *
 * Determinism: no Random, no clock, no generated IDs. Every asserted value is
 * a literal. Float comparisons use an explicit tolerance (TOLERANCE) rather
 * than raw ordering, per the JSON-boundary invariant.
 */
class WeightResolverFalsificationTest {

    private static final double TOLERANCE = 1e-9;

    private static final RegistryEntity T1 =
            new RegistryEntity("t1-core-signal", EntityTier.T1, 1.0, 1.5);
    private static final RegistryEntity T2 =
            new RegistryEntity("t2-context-bundle", EntityTier.T2, 2.5, 4.0);
    private static final RegistryEntity T3 =
            new RegistryEntity("t3-ontology-root", EntityTier.T3, 5.0, 8.0);

    private final WeightResolver resolver = new WeightResolver();

    /**
     * The full multiplier matrix from the Acceptance Criteria, plus the
     * malformed values the brief never enumerated.
     */
    static Stream<Arguments> multiplierMatrix() {
        return Stream.of(
                Arguments.of(0.0),
                Arguments.of(1.0),
                Arguments.of(1.5),
                Arguments.of(2.0),
                Arguments.of(10.0),
                Arguments.of(1e6),
                Arguments.of(-1.0),
                Arguments.of(Double.NaN),
                Arguments.of(Double.POSITIVE_INFINITY),
                Arguments.of(Double.NEGATIVE_INFINITY),
                Arguments.of((Double) null));
    }

    private static boolean isRejected(double multiplier) {
        return Double.isNaN(multiplier)
                || Double.isInfinite(multiplier)
                || multiplier < 0.0;
    }

    @ParameterizedTest(name = "T1 with multiplier {0}")
    @MethodSource("multiplierMatrix")
    @DisplayName("T1 never exceeds its 1.5 hard ceiling")
    void t1NeverExceedsCeiling(Double multiplier) {
        if (multiplier == null) {
            WeightValidationException ex = assertThrows(
                    WeightValidationException.class, () -> resolver.resolve(T1, null));
            assertEquals(WeightValidationException.Code.NULL_MULTIPLIER, ex.code());
            return;
        }
        if (isRejected(multiplier)) {
            assertThrows(WeightValidationException.class, () -> resolver.resolve(T1, multiplier));
            return;
        }
        double effective = resolver.resolve(T1, multiplier);
        assertTrue(effective <= 1.5 + TOLERANCE,
                "T1 effective weight " + effective + " exceeded 1.5 for multiplier " + multiplier);
        assertTrue(effective >= 0.0, "T1 effective weight must be non-negative");
    }

    @ParameterizedTest(name = "T2 with multiplier {0}")
    @MethodSource("multiplierMatrix")
    @DisplayName("T2 never exceeds its 4.0 ceiling")
    void t2NeverExceedsCeiling(Double multiplier) {
        if (multiplier == null || isRejected(multiplier)) {
            assertThrows(WeightValidationException.class, () -> resolver.resolve(T2, multiplier));
            return;
        }
        double effective = resolver.resolve(T2, multiplier);
        assertTrue(effective <= 4.0 + TOLERANCE,
                "T2 effective weight " + effective + " exceeded 4.0 for multiplier " + multiplier);
    }

    @ParameterizedTest(name = "T3 with multiplier {0}")
    @MethodSource("multiplierMatrix")
    @DisplayName("T3 never exceeds its 8.0 ceiling")
    void t3NeverExceedsCeiling(Double multiplier) {
        if (multiplier == null || isRejected(multiplier)) {
            assertThrows(WeightValidationException.class, () -> resolver.resolve(T3, multiplier));
            return;
        }
        double effective = resolver.resolve(T3, multiplier);
        assertTrue(effective <= 8.0 + TOLERANCE,
                "T3 effective weight " + effective + " exceeded 8.0 for multiplier " + multiplier);
    }

    @Test
    @DisplayName("T3 >> T2 >> T1 tier order holds at multiplier 1.0")
    void tierOrderHoldsAtUnitMultiplier() {
        double t1 = resolver.resolve(T1, 1.0);
        double t2 = resolver.resolve(T2, 1.0);
        double t3 = resolver.resolve(T3, 1.0);
        assertTrue(t3 > t2, "T3 must outrank T2");
        assertTrue(t2 > t1, "T2 must outrank T1");
    }

    @Test
    @DisplayName("T3 >> T2 >> T1 tier order survives a saturating multiplier")
    void tierOrderHoldsAtSaturation() {
        double t1 = resolver.resolve(T1, 1e6);
        double t2 = resolver.resolve(T2, 1e6);
        double t3 = resolver.resolve(T3, 1e6);
        assertEquals(1.5, t1, TOLERANCE);
        assertEquals(4.0, t2, TOLERANCE);
        assertEquals(8.0, t3, TOLERANCE);
        assertTrue(t3 > t2 && t2 > t1, "tier order must survive saturation");
    }

    @Test
    @DisplayName("zero multiplier collapses every tier to zero")
    void zeroMultiplierCollapsesToZero() {
        assertEquals(0.0, resolver.resolve(T1, 0.0), TOLERANCE);
        assertEquals(0.0, resolver.resolve(T2, 0.0), TOLERANCE);
        assertEquals(0.0, resolver.resolve(T3, 0.0), TOLERANCE);
    }

    @Test
    @DisplayName("rejected multipliers carry distinct coded errors")
    void rejectedMultipliersCarryCodedErrors() {
        assertEquals(WeightValidationException.Code.NULL_MULTIPLIER,
                assertThrows(WeightValidationException.class, () -> resolver.resolve(T1, null)).code());
        assertEquals(WeightValidationException.Code.NEGATIVE_MULTIPLIER,
                assertThrows(WeightValidationException.class, () -> resolver.resolve(T1, -1.0)).code());
        assertEquals(WeightValidationException.Code.NON_FINITE_MULTIPLIER,
                assertThrows(WeightValidationException.class, () -> resolver.resolve(T1, Double.NaN)).code());
        assertEquals(WeightValidationException.Code.NON_FINITE_MULTIPLIER,
                assertThrows(WeightValidationException.class,
                        () -> resolver.resolve(T1, Double.POSITIVE_INFINITY)).code());
    }

    @Test
    @DisplayName("mixed-tier ranking matches effective weights and never recomputes")
    void mixedTierRankingMatchesEffectiveWeights() {
        EntityRanking ranking = new EntityRanking(resolver);
        List<EntityRanking.Ranked> ranked = ranking.rank(List.of(T1, T2, T3), 2.0);

        assertEquals(3, ranked.size());
        assertEquals("t3-ontology-root", ranked.get(0).entity().id());
        assertEquals("t2-context-bundle", ranked.get(1).entity().id());
        assertEquals("t1-core-signal", ranked.get(2).entity().id());

        // The ranking must expose the resolved weight, not a recomputation.
        assertEquals(8.0, ranked.get(0).effectiveWeight(), TOLERANCE);
        assertEquals(4.0, ranked.get(1).effectiveWeight(), TOLERANCE);
        assertEquals(1.5, ranked.get(2).effectiveWeight(), TOLERANCE);

        // Cross-check: every ranked weight equals a direct resolver call.
        for (EntityRanking.Ranked r : ranked) {
            assertEquals(resolver.resolve(r.entity(), 2.0), r.effectiveWeight(), TOLERANCE);
        }
    }

    @Test
    @DisplayName("falsification matrix size is reported")
    void falsificationMatrixSizeIsReported() {
        long size = multiplierMatrix().count();
        assertTrue(size >= 9, "falsification matrix must cover at least 9 multiplier values, got " + size);
        System.out.println("[falsification] multiplier matrix size = " + size
                + " (x3 tiers = " + (size * 3) + " resolver attacks)");
    }
}
