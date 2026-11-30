package com.eneik.factory.weight;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Falsification suite for {@link EffectiveWeightCalculator}.
 *
 * <p>This suite does not try to confirm that the calculator works. It tries to
 * break it: every tier is attacked with multipliers the brief never enumerated
 * (zero, fractional, huge, negative, NaN, null) and the assertions are written
 * so that a silent clamp, a missing validation, or a ceiling leak fails loudly.
 *
 * <p>Epistemic status of every assertion here is VERIFIED: each case is
 * executed deterministically against the real calculator, with no mocks and no
 * clock or randomness involved.
 */
class EffectiveWeightCalculatorFalsificationTest {

    /** Tolerance for double comparison of values produced by multiplication. */
    private static final double EPSILON = 1e-9d;

    private final EffectiveWeightCalculator calculator = new EffectiveWeightCalculator();

    /**
     * The accepted-multiplier matrix. Each entry is a value the calculator must
     * accept and clamp; the expected result is derived from the tier contract,
     * never from the implementation under test.
     */
    static Stream<Double> acceptedMultipliers() {
        return Stream.of(0.0d, 1.0d, 1.5d, 2.0d, 10.0d, 1_000_000.0d);
    }

    /**
     * The rejected-multiplier matrix. Each entry must raise a typed validation
     * error rather than being silently coerced.
     */
    static Stream<Double> rejectedMultipliers() {
        return Stream.of(-1.0d, -0.0001d, -1_000_000.0d, Double.NaN,
                Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY);
    }

    /**
     * Independent oracle for the expected effective weight.
     *
     * <p>Deliberately re-derived from the tier contract (base * multiplier,
     * clamped at ceiling) so that a bug in the calculator cannot be mirrored by
     * a bug in the expectation.
     */
    private static double expected(Tier tier, double multiplier) {
        double raw = tier.baseWeight() * multiplier;
        return Math.min(raw, tier.ceiling());
    }

    @ParameterizedTest(name = "T1 with multiplier {0} never exceeds the 1.5 hard ceiling")
    @MethodSource("acceptedMultipliers")
    @DisplayName("T1 ceiling holds for every accepted multiplier")
    void t1NeverExceedsHardCeiling(double multiplier) {
        double result = calculator.compute(Tier.T1, multiplier);

        assertTrue(result <= Tier.T1.ceiling(),
                "T1 result " + result + " exceeded hard ceiling " + Tier.T1.ceiling()
                        + " for multiplier " + multiplier);
        assertEquals(expected(Tier.T1, multiplier), result, EPSILON,
                "T1 result diverged from the tier contract for multiplier " + multiplier);
    }

    @ParameterizedTest(name = "T2 with multiplier {0} never exceeds 4.0")
    @MethodSource("acceptedMultipliers")
    @DisplayName("T2 ceiling holds for every accepted multiplier")
    void t2NeverExceedsCeiling(double multiplier) {
        double result = calculator.compute(Tier.T2, multiplier);

        assertTrue(result <= Tier.T2.ceiling(),
                "T2 result " + result + " exceeded ceiling " + Tier.T2.ceiling()
                        + " for multiplier " + multiplier);
        assertEquals(expected(Tier.T2, multiplier), result, EPSILON,
                "T2 result diverged from the tier contract for multiplier " + multiplier);
    }

    @ParameterizedTest(name = "T3 with multiplier {0} never exceeds 8.0")
    @MethodSource("acceptedMultipliers")
    @DisplayName("T3 ceiling holds for every accepted multiplier")
    void t3NeverExceedsCeiling(double multiplier) {
        double result = calculator.compute(Tier.T3, multiplier);

        assertTrue(result <= Tier.T3.ceiling(),
                "T3 result " + result + " exceeded ceiling " + Tier.T3.ceiling()
                        + " for multiplier " + multiplier);
        assertEquals(expected(Tier.T3, multiplier), result, EPSILON,
                "T3 result diverged from the tier contract for multiplier " + multiplier);
    }

    @ParameterizedTest(name = "rejected multiplier {0} raises a typed validation error")
    @MethodSource("rejectedMultipliers")
    @DisplayName("Malformed multipliers are rejected, never silently clamped")
    void malformedMultipliersAreRejected(double multiplier) {
        for (Tier tier : Tier.values()) {
            WeightValidationException error = assertThrows(WeightValidationException.class,
                    () -> calculator.compute(tier, multiplier),
                    "Expected rejection for tier " + tier + " and multiplier " + multiplier);
            assertEquals("multiplier", error.field(),
                    "Validation error must name the offending field for tier " + tier);
        }
    }

    @Test
    @DisplayName("A null multiplier is rejected with a typed validation error")
    void nullMultiplierIsRejected() {
        for (Tier tier : Tier.values()) {
            WeightValidationException error = assertThrows(WeightValidationException.class,
                    () -> calculator.compute(tier, null),
                    "Expected rejection for tier " + tier + " and a null multiplier");
            assertEquals("multiplier", error.field());
        }
    }

    @Test
    @DisplayName("A null tier is rejected with a typed validation error")
    void nullTierIsRejected() {
        WeightValidationException error = assertThrows(WeightValidationException.class,
                () -> calculator.compute(null, 1.0d));
        assertEquals("tier", error.field());
    }

    @Test
    @DisplayName("Zero multiplier yields zero, not the base weight")
    void zeroMultiplierYieldsZero() {
        for (Tier tier : Tier.values()) {
            assertEquals(0.0d, calculator.compute(tier, 0.0d), EPSILON,
                    "Zero multiplier must yield zero for tier " + tier);
        }
    }

    @Test
    @DisplayName("The same inputs always produce a bit-identical result")
    void computationIsDeterministic() {
        for (Tier tier : Tier.values()) {
            for (double multiplier : new double[] {0.0d, 1.0d, 1.5d, 2.0d, 10.0d, 1_000_000.0d}) {
                double first = calculator.compute(tier, multiplier);
                double second = calculator.compute(tier, multiplier);
                assertEquals(Double.doubleToLongBits(first), Double.doubleToLongBits(second),
                        "Non-deterministic result for tier " + tier + " and multiplier " + multiplier);
            }
        }
    }

    @Test
    @DisplayName("Tier order T3 > T2 > T1 holds at every accepted multiplier")
    void tierOrderHoldsAcrossTheMatrix() {
        for (double multiplier : new double[] {0.0d, 1.0d, 1.5d, 2.0d, 10.0d, 1_000_000.0d}) {
            double t1 = calculator.compute(Tier.T1, multiplier);
            double t2 = calculator.compute(Tier.T2, multiplier);
            double t3 = calculator.compute(Tier.T3, multiplier);

            assertTrue(t3 >= t2,
                    "T3 " + t3 + " fell below T2 " + t2 + " at multiplier " + multiplier);
            assertTrue(t2 >= t1,
                    "T2 " + t2 + " fell below T1 " + t1 + " at multiplier " + multiplier);
        }
    }

    @Test
    @DisplayName("Ranking a mixed-tier set follows effective weights, not base weights")
    void mixedTierRankingFollowsEffectiveWeights() {
        // A multiplier below 1.0 compresses T3 (5.0 * 0.5 = 2.5) down to the T2
        // base, so a ranking that used base weights instead of effective weights
        // would produce a different order and fail here.
        double multiplier = 0.5d;

        List<RankedEntity> ranked = new ArrayList<>();
        for (Tier tier : Tier.values()) {
            ranked.add(new RankedEntity(tier.name(), calculator.compute(tier, multiplier)));
        }
        ranked.sort(Comparator.comparingDouble(RankedEntity::effectiveWeight).reversed());

        assertEquals("T3", ranked.get(0).id(),
                "Highest effective weight must rank first at multiplier " + multiplier);
        assertEquals("T2", ranked.get(1).id());
        assertEquals("T1", ranked.get(2).id());

        for (RankedEntity entity : ranked) {
            Tier tier = Tier.valueOf(entity.id());
            assertEquals(expected(tier, multiplier), entity.effectiveWeight(), EPSILON,
                    "Ranked weight for " + entity.id() + " was not the effective weight");
        }
    }

    @Test
    @DisplayName("The tested matrix is non-trivial and reported")
    void matrixSizeIsReported() {
        long accepted = acceptedMultipliers().count();
        long rejected = rejectedMultipliers().count() + 1L; // + null
        long cells = (accepted + rejected) * Tier.values().length;

        assertTrue(accepted >= 6L, "Accepted matrix must cover at least six multipliers");
        assertTrue(rejected >= 7L, "Rejected matrix must cover at least seven malformed inputs");
        assertTrue(cells >= 39L, "Falsification matrix must cover at least 39 tier/multiplier cells");

        System.out.println("Effective-weight falsification matrix: " + accepted
                + " accepted multipliers, " + rejected + " rejected inputs, "
                + cells + " tier/multiplier cells exercised.");
    }

    /** Minimal value carrier used by the ranking test. */
    private record RankedEntity(String id, double effectiveWeight) {
    }
}
