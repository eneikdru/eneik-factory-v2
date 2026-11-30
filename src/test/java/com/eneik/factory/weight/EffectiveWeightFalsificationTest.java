package com.eneik.factory.weight;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Falsification suite for the effective-weight resolver.
 *
 * <p>This suite does not try to confirm that the calculator works. It tries to
 * break it: every tier is attacked with multipliers the original brief never
 * enumerated (zero, fractional, huge, negative, NaN, null) and the assertions
 * state the invariant that must survive the attack.
 *
 * <p>Invariants under test:
 * <ul>
 *   <li>T1 can never exceed 1.5 through any accepted multiplier.</li>
 *   <li>T2 can never exceed 4.0 and T3 can never exceed 8.0.</li>
 *   <li>Negative, NaN, infinite and null multipliers are rejected with the
 *       coded {@link WeightValidationException}, never silently clamped.</li>
 *   <li>Resolution is deterministic: the same input yields a bit-identical
 *       result.</li>
 * </ul>
 */
class EffectiveWeightFalsificationTest {

    /** Absolute tolerance for double comparisons of weight values. */
    private static final double EPSILON = 1e-9d;

    private final EffectiveWeightCalculator calculator = new EffectiveWeightCalculator();

    /**
     * The accepted half of the falsification matrix: every value here is a
     * legal multiplier and must resolve to a value at or below the tier
     * ceiling.
     */
    static Stream<Arguments> acceptedMultipliers() {
        double[] multipliers = {0.0d, 1.0d, 1.5d, 2.0d, 10.0d, 1_000_000.0d};
        List<Arguments> cases = new ArrayList<>();
        for (Tier tier : Tier.values()) {
            for (double multiplier : multipliers) {
                cases.add(Arguments.of(tier, multiplier));
            }
        }
        return cases.stream();
    }

    /**
     * The rejected half of the falsification matrix: values that must raise a
     * coded validation error rather than produce a weight.
     */
    static Stream<Arguments> rejectedMultipliers() {
        List<Arguments> cases = new ArrayList<>();
        for (Tier tier : Tier.values()) {
            cases.add(Arguments.of(tier, -1.0d));
            cases.add(Arguments.of(tier, -1_000_000.0d));
            cases.add(Arguments.of(tier, Double.NaN));
            cases.add(Arguments.of(tier, Double.POSITIVE_INFINITY));
            cases.add(Arguments.of(tier, Double.NEGATIVE_INFINITY));
            cases.add(Arguments.of(tier, null));
        }
        return cases.stream();
    }

    @ParameterizedTest(name = "{0} with multiplier {1} stays within its ceiling")
    @MethodSource("acceptedMultipliers")
    @DisplayName("accepted multipliers never breach the tier ceiling")
    void acceptedMultipliersNeverBreachCeiling(Tier tier, double multiplier) {
        double effective = calculator.compute(tier, multiplier);

        assertTrue(
                effective <= tier.ceiling() + EPSILON,
                () -> String.format(
                        "%s resolved to %s for multiplier %s, above ceiling %s",
                        tier, effective, multiplier, tier.ceiling()));
        assertTrue(
                effective >= 0.0d,
                () -> String.format(
                        "%s resolved to a negative weight %s for multiplier %s",
                        tier, effective, multiplier));
    }

    @Test
    @DisplayName("T1 hard ceiling of 1.5 holds for every accepted multiplier")
    void t1NeverExceedsHardCeiling() {
        double[] multipliers = {0.0d, 1.0d, 1.5d, 2.0d, 10.0d, 1_000_000.0d};
        for (double multiplier : multipliers) {
            double effective = calculator.compute(Tier.T1, multiplier);
            assertTrue(
                    effective <= 1.5d + EPSILON,
                    () -> "T1 breached its 1.5 ceiling: " + effective
                            + " for multiplier " + multiplier);
        }
    }

    @Test
    @DisplayName("T2 ceiling of 4.0 and T3 ceiling of 8.0 hold for extreme multipliers")
    void t2AndT3NeverExceedTheirCeilings() {
        double[] multipliers = {2.0d, 10.0d, 1_000_000.0d};
        for (double multiplier : multipliers) {
            double t2 = calculator.compute(Tier.T2, multiplier);
            double t3 = calculator.compute(Tier.T3, multiplier);
            assertTrue(t2 <= 4.0d + EPSILON, () -> "T2 breached 4.0: " + t2);
            assertTrue(t3 <= 8.0d + EPSILON, () -> "T3 breached 8.0: " + t3);
        }
    }

    @Test
    @DisplayName("tier order T3 > T2 > T1 is preserved at the ceiling")
    void tierOrderIsPreservedAtTheCeiling() {
        double huge = 1_000_000.0d;
        double t1 = calculator.compute(Tier.T1, huge);
        double t2 = calculator.compute(Tier.T2, huge);
        double t3 = calculator.compute(Tier.T3, huge);

        assertTrue(t3 > t2, () -> "T3 (" + t3 + ") must exceed T2 (" + t2 + ")");
        assertTrue(t2 > t1, () -> "T2 (" + t2 + ") must exceed T1 (" + t1 + ")");
    }

    @ParameterizedTest(name = "{0} rejects multiplier {1} with a coded error")
    @MethodSource("rejectedMultipliers")
    @DisplayName("malformed multipliers raise the coded validation error")
    void malformedMultipliersAreRejected(Tier tier, Double multiplier) {
        WeightValidationException error = assertThrows(
                WeightValidationException.class,
                () -> calculator.compute(tier, multiplier));

        assertEquals("multiplier", error.field());
        assertTrue(
                error.getMessage() != null && !error.getMessage().isEmpty(),
                "validation error must carry a message");
    }

    @Test
    @DisplayName("a null tier is rejected with a coded error")
    void nullTierIsRejected() {
        WeightValidationException error = assertThrows(
                WeightValidationException.class,
                () -> calculator.compute(null, 1.0d));

        assertEquals("tier", error.field());
    }

    @Test
    @DisplayName("resolution is deterministic for the same input")
    void resolutionIsDeterministic() {
        double first = calculator.compute(Tier.T2, 3.0d);
        double second = calculator.compute(Tier.T2, 3.0d);

        assertEquals(
                Double.doubleToLongBits(first),
                Double.doubleToLongBits(second),
                "the same input must produce a bit-identical result");
    }

    @Test
    @DisplayName("the tested falsification matrix is non-trivial")
    void matrixSizeIsReported() {
        long accepted = acceptedMultipliers().count();
        long rejected = rejectedMultipliers().count();

        assertTrue(accepted >= 18, "accepted matrix must cover every tier: " + accepted);
        assertTrue(rejected >= 18, "rejected matrix must cover every tier: " + rejected);
        System.out.println(
                "falsification matrix: " + accepted + " accepted + " + rejected
                        + " rejected = " + (accepted + rejected) + " cases");
    }
}
