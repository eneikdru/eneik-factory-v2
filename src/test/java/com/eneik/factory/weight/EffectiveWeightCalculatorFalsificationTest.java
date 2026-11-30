package com.eneik.factory.weight;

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
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Falsification suite for {@link EffectiveWeightCalculator}.
 *
 * <p>This suite does not try to confirm that the calculator works. It tries to
 * break it: it feeds the resolver the extreme and malformed multipliers the
 * brief never enumerated and asserts that no accepted result can escape the
 * tier ceiling, and that every rejected value produces the coded validation
 * error rather than a silent clamp.
 *
 * <p>The tested matrix is enumerated explicitly below and its size is asserted
 * so the report always states how many input combinations were attacked.
 */
class EffectiveWeightCalculatorFalsificationTest {

    private final EffectiveWeightCalculator calculator = new EffectiveWeightCalculator();

    /**
     * The full falsification matrix: zero, identity, the T1 boundary, values
     * above every ceiling, a huge finite value, and the malformed values that
     * must be rejected with a typed error.
     */
    private static final List<Double> MULTIPLIER_MATRIX = List.of(
            0.0d,
            1.0d,
            1.5d,
            2.0d,
            10.0d,
            1_000_000.0d,
            -1.0d,
            -0.0001d,
            Double.NaN,
            Double.POSITIVE_INFINITY,
            Double.NEGATIVE_INFINITY);

    /**
     * Multipliers that the calculator must accept (finite and non-negative).
     */
    private static final List<Double> ACCEPTED_MULTIPLIERS = List.of(
            0.0d,
            1.0d,
            1.5d,
            2.0d,
            10.0d,
            1_000_000.0d);

    /**
     * Multipliers that the calculator must reject with a typed error.
     */
    private static final List<Double> REJECTED_MULTIPLIERS = List.of(
            -1.0d,
            -0.0001d,
            Double.NaN,
            Double.POSITIVE_INFINITY,
            Double.NEGATIVE_INFINITY);

    static Stream<Arguments> acceptedMatrix() {
        return Stream.of(Tier.values())
                .flatMap(tier -> ACCEPTED_MULTIPLIERS.stream()
                        .map(multiplier -> Arguments.of(tier, multiplier)));
    }

    static Stream<Arguments> rejectedMatrix() {
        return Stream.of(Tier.values())
                .flatMap(tier -> REJECTED_MULTIPLIERS.stream()
                        .map(multiplier -> Arguments.of(tier, multiplier)));
    }

    @Test
    @DisplayName("the falsification matrix is non-trivial and covers every tier")
    void matrixSizeIsReported() {
        int combinations = Tier.values().length * MULTIPLIER_MATRIX.size();
        assertEquals(33, combinations,
                "tested matrix must be 3 tiers x 11 multipliers = 33 combinations");
        assertEquals(11, MULTIPLIER_MATRIX.size());
        assertEquals(6, ACCEPTED_MULTIPLIERS.size());
        assertEquals(5, REJECTED_MULTIPLIERS.size());
    }

    @ParameterizedTest(name = "{0} with multiplier {1} never exceeds its ceiling")
    @MethodSource("acceptedMatrix")
    @DisplayName("accepted multipliers are clamped to the tier ceiling")
    void acceptedMultipliersNeverExceedCeiling(Tier tier, double multiplier) {
        double effective = calculator.compute(tier, multiplier);

        assertTrue(effective <= tier.ceiling(),
                () -> "effective weight " + effective + " exceeded ceiling "
                        + tier.ceiling() + " for " + tier + " at multiplier " + multiplier);
        assertTrue(effective >= 0.0d,
                () -> "effective weight must never be negative, got " + effective);
    }

    @ParameterizedTest(name = "{0} with multiplier {1} is rejected with a typed error")
    @MethodSource("rejectedMatrix")
    @DisplayName("malformed multipliers produce the coded validation error")
    void rejectedMultipliersProduceTypedError(Tier tier, double multiplier) {
        WeightValidationException error = assertThrows(WeightValidationException.class,
                () -> calculator.compute(tier, multiplier),
                () -> "multiplier " + multiplier + " must be rejected for " + tier);

        assertEquals("multiplier", error.field(),
                "the coded error must name the offending field");
    }

    @Test
    @DisplayName("T1 never exceeds 1.5 under any accepted multiplier")
    void t1HardCeilingHolds() {
        for (double multiplier : ACCEPTED_MULTIPLIERS) {
            double effective = calculator.compute(Tier.T1, multiplier);
            assertTrue(effective <= 1.5d,
                    () -> "T1 escaped its hard ceiling at multiplier " + multiplier
                            + ": " + effective);
        }
        assertEquals(1.5d, calculator.compute(Tier.T1, 1_000_000.0d), 0.0d,
                "T1 must saturate exactly at 1.5 for an enormous multiplier");
    }

    @Test
    @DisplayName("T2 never exceeds 4.0 under any accepted multiplier")
    void t2CeilingHolds() {
        for (double multiplier : ACCEPTED_MULTIPLIERS) {
            double effective = calculator.compute(Tier.T2, multiplier);
            assertTrue(effective <= 4.0d,
                    () -> "T2 escaped its ceiling at multiplier " + multiplier
                            + ": " + effective);
        }
        assertEquals(4.0d, calculator.compute(Tier.T2, 1_000_000.0d), 0.0d,
                "T2 must saturate exactly at 4.0 for an enormous multiplier");
    }

    @Test
    @DisplayName("T3 never exceeds 8.0 under any accepted multiplier")
    void t3CeilingHolds() {
        for (double multiplier : ACCEPTED_MULTIPLIERS) {
            double effective = calculator.compute(Tier.T3, multiplier);
            assertTrue(effective <= 8.0d,
                    () -> "T3 escaped its ceiling at multiplier " + multiplier
                            + ": " + effective);
        }
        assertEquals(8.0d, calculator.compute(Tier.T3, 1_000_000.0d), 0.0d,
                "T3 must saturate exactly at 8.0 for an enormous multiplier");
    }

    @Test
    @DisplayName("tier order T3 >> T2 >> T1 holds at every accepted multiplier")
    void tierOrderHoldsAcrossMatrix() {
        for (double multiplier : ACCEPTED_MULTIPLIERS) {
            double t1 = calculator.compute(Tier.T1, multiplier);
            double t2 = calculator.compute(Tier.T2, multiplier);
            double t3 = calculator.compute(Tier.T3, multiplier);

            assertTrue(t3 >= t2,
                    () -> "T3 must dominate T2 at multiplier " + multiplier);
            assertTrue(t2 >= t1,
                    () -> "T2 must dominate T1 at multiplier " + multiplier);
        }
    }

    @Test
    @DisplayName("a null tier is rejected with a typed error")
    void nullTierIsRejected() {
        WeightValidationException error = assertThrows(WeightValidationException.class,
                () -> calculator.compute(null, 1.0d));
        assertEquals("tier", error.field());
    }

    @Test
    @DisplayName("a null multiplier is rejected with a typed error")
    void nullMultiplierIsRejected() {
        WeightValidationException error = assertThrows(WeightValidationException.class,
                () -> calculator.compute(Tier.T1, null));
        assertEquals("multiplier", error.field());
    }

    @ParameterizedTest(name = "{0} is deterministic at multiplier 1.0")
    @ValueSource(strings = {"T1", "T2", "T3"})
    @DisplayName("the same inputs always produce a bit-identical result")
    void computationIsDeterministic(String tierName) {
        Tier tier = Tier.valueOf(tierName);
        double first = calculator.compute(tier, 1.0d);
        for (int i = 0; i < 100; i++) {
            assertEquals(first, calculator.compute(tier, 1.0d), 0.0d,
                    "repeated computation must be bit-identical");
        }
    }
}
