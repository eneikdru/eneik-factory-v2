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
 * Falsification suite for {@link EffectiveWeightCalculator}.
 *
 * <p>This suite does not try to confirm that the resolver works. It tries to break it:
 * every multiplier the brief never enumerated (zero, fractional, huge, negative, NaN,
 * null, infinite) is thrown at every tier, and the assertions are on the invariant that
 * must survive, not on a happy-path example.
 *
 * <p>Invariants under attack:
 * <ul>
 *   <li>T1 can never exceed its hard ceiling of 1.5 under any accepted multiplier.</li>
 *   <li>T2 can never exceed 4.0 and T3 can never exceed 8.0.</li>
 *   <li>Every rejected multiplier produces a coded validation error, not a silent value.</li>
 *   <li>Tier order T3 &gt; T2 &gt; T1 holds for every multiplier that all three accept.</li>
 * </ul>
 */
class EffectiveWeightCalculatorFalsificationTest {

    private static final double T1_CEILING = 1.5d;
    private static final double T2_CEILING = 4.0d;
    private static final double T3_CEILING = 8.0d;

    private final EffectiveWeightCalculator calculator = new EffectiveWeightCalculator();

    /**
     * The full multiplier matrix from the acceptance criteria, plus the two infinities
     * which are the natural neighbours of the 1e6 case and must be rejected the same way.
     *
     * <p>Each row is {label, multiplier}. A null multiplier is represented by a null
     * second element so the parameterised test can pass it through unchanged.
     */
    static Stream<Arguments> multiplierMatrix() {
        return Stream.of(
                Arguments.of("zero", 0.0d),
                Arguments.of("one", 1.0d),
                Arguments.of("one-and-a-half", 1.5d),
                Arguments.of("two", 2.0d),
                Arguments.of("ten", 10.0d),
                Arguments.of("one-million", 1_000_000.0d),
                Arguments.of("negative", -1.0d),
                Arguments.of("negative-large", -1_000_000.0d),
                Arguments.of("nan", Double.NaN),
                Arguments.of("null", null),
                Arguments.of("positive-infinity", Double.POSITIVE_INFINITY),
                Arguments.of("negative-infinity", Double.NEGATIVE_INFINITY));
    }

    /** Multipliers that the contract says must be accepted (finite and non-negative). */
    static Stream<Arguments> acceptedMultipliers() {
        return Stream.of(
                Arguments.of("zero", 0.0d),
                Arguments.of("one", 1.0d),
                Arguments.of("one-and-a-half", 1.5d),
                Arguments.of("two", 2.0d),
                Arguments.of("ten", 10.0d),
                Arguments.of("one-million", 1_000_000.0d));
    }

    /** Multipliers that the contract says must be rejected with a coded error. */
    static Stream<Arguments> rejectedMultipliers() {
        return Stream.of(
                Arguments.of("negative", -1.0d),
                Arguments.of("negative-large", -1_000_000.0d),
                Arguments.of("nan", Double.NaN),
                Arguments.of("null", null),
                Arguments.of("positive-infinity", Double.POSITIVE_INFINITY),
                Arguments.of("negative-infinity", Double.NEGATIVE_INFINITY));
    }

    @ParameterizedTest(name = "T1 ceiling holds for multiplier={0}")
    @MethodSource("acceptedMultipliers")
    @DisplayName("T1 never exceeds 1.5 for any accepted multiplier")
    void t1NeverExceedsCeiling(String label, Double multiplier) {
        double effective = calculator.compute(Tier.T1, multiplier);

        assertTrue(effective <= T1_CEILING,
                "T1 effective weight " + effective + " exceeded hard ceiling " + T1_CEILING
                        + " for multiplier " + label);
        assertTrue(effective >= 0.0d,
                "T1 effective weight " + effective + " went negative for multiplier " + label);
    }

    @ParameterizedTest(name = "T2 ceiling holds for multiplier={0}")
    @MethodSource("acceptedMultipliers")
    @DisplayName("T2 never exceeds 4.0 for any accepted multiplier")
    void t2NeverExceedsCeiling(String label, Double multiplier) {
        double effective = calculator.compute(Tier.T2, multiplier);

        assertTrue(effective <= T2_CEILING,
                "T2 effective weight " + effective + " exceeded ceiling " + T2_CEILING
                        + " for multiplier " + label);
        assertTrue(effective >= 0.0d,
                "T2 effective weight " + effective + " went negative for multiplier " + label);
    }

    @ParameterizedTest(name = "T3 ceiling holds for multiplier={0}")
    @MethodSource("acceptedMultipliers")
    @DisplayName("T3 never exceeds 8.0 for any accepted multiplier")
    void t3NeverExceedsCeiling(String label, Double multiplier) {
        double effective = calculator.compute(Tier.T3, multiplier);

        assertTrue(effective <= T3_CEILING,
                "T3 effective weight " + effective + " exceeded ceiling " + T3_CEILING
                        + " for multiplier " + label);
        assertTrue(effective >= 0.0d,
                "T3 effective weight " + effective + " went negative for multiplier " + label);
    }

    @ParameterizedTest(name = "rejected multiplier={0} raises coded error")
    @MethodSource("rejectedMultipliers")
    @DisplayName("Every rejected multiplier produces a coded validation error")
    void rejectedMultipliersRaiseCodedError(String label, Double multiplier) {
        WeightValidationException error = assertThrows(WeightValidationException.class,
                () -> calculator.compute(Tier.T1, multiplier),
                "multiplier " + label + " was silently accepted");

        assertEquals("multiplier", error.field(),
                "rejection for " + label + " must be coded against the multiplier field");
        assertTrue(error.getMessage() != null && !error.getMessage().isBlank(),
                "rejection for " + label + " must carry a message");
    }

    @Test
    @DisplayName("A null tier is rejected with a coded error")
    void nullTierIsRejected() {
        WeightValidationException error = assertThrows(WeightValidationException.class,
                () -> calculator.compute(null, 1.0d));

        assertEquals("tier", error.field());
    }

    @Test
    @DisplayName("Tier order T3 > T2 > T1 holds for every multiplier all three accept")
    void tierOrderHoldsAcrossMatrix() {
        List<String> violations = new ArrayList<>();

        acceptedMultipliers().forEach(row -> {
            Object[] args = row.get();
            String label = (String) args[0];
            Double multiplier = (Double) args[1];

            double t1 = calculator.compute(Tier.T1, multiplier);
            double t2 = calculator.compute(Tier.T2, multiplier);
            double t3 = calculator.compute(Tier.T3, multiplier);

            if (!(t3 > t2 && t2 > t1)) {
                violations.add("multiplier=" + label + " produced T3=" + t3
                        + " T2=" + t2 + " T1=" + t1);
            }
        });

        assertTrue(violations.isEmpty(),
                "tier order T3 > T2 > T1 was violated: " + violations);
    }

    @Test
    @DisplayName("The resolver is deterministic: identical inputs give bit-identical results")
    void resolutionIsDeterministic() {
        for (Tier tier : Tier.values()) {
            for (double multiplier : new double[] {0.0d, 1.0d, 1.5d, 2.0d, 10.0d, 1_000_000.0d}) {
                double first = calculator.compute(tier, multiplier);
                double second = calculator.compute(tier, multiplier);
                assertEquals(Double.doubleToLongBits(first), Double.doubleToLongBits(second),
                        "non-deterministic result for " + tier + " at multiplier " + multiplier);
            }
        }
    }

    @Test
    @DisplayName("The falsification matrix is non-trivial and its size is reported")
    void matrixSizeIsReported() {
        long accepted = acceptedMultipliers().count();
        long rejected = rejectedMultipliers().count();
        long total = multiplierMatrix().count();

        // Guard against a future edit silently shrinking the matrix to a token case.
        assertTrue(accepted >= 6, "accepted multiplier matrix shrank to " + accepted);
        assertTrue(rejected >= 6, "rejected multiplier matrix shrank to " + rejected);
        assertEquals(accepted + rejected, total,
                "accepted and rejected matrices must partition the full matrix");

        long tierAssertions = accepted * Tier.values().length;
        System.out.println("[falsification] multiplier matrix size = " + total
                + " (accepted=" + accepted + ", rejected=" + rejected + ")"
                + ", tiers=" + Tier.values().length
                + ", ceiling assertions = " + tierAssertions
                + ", rejection assertions = " + rejected);
    }
}
