package com.eneik.factory.weight;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Falsification suite for {@link EffectiveWeightCalculator}.
 *
 * <p>Popper D008: a green run is only meaningful if the suite actively tries to
 * break the ceiling. This suite attacks the calculator with extreme and
 * malformed multipliers and asserts two things for every input:
 * <ul>
 *   <li>every accepted result is at most the tier ceiling, and</li>
 *   <li>every rejected input raises the coded {@link WeightValidationException}.</li>
 * </ul>
 *
 * <p>The tested matrix is 3 tiers x 9 multipliers = 27 parameterised cases,
 * plus the ordering and determinism checks below.
 */
class EffectiveWeightCalculatorFalsificationTest {

    private static final double T1_CEILING = 1.5d;
    private static final double T2_CEILING = 4.0d;
    private static final double T3_CEILING = 8.0d;

    private final EffectiveWeightCalculator calculator = new EffectiveWeightCalculator();

    /**
     * The multiplier matrix from the acceptance criteria. {@code null} is
     * represented by a sentinel because JUnit parameter sources cannot carry a
     * bare null inside a primitive-friendly stream.
     */
    static Stream<Double> multiplierMatrix() {
        return Stream.of(0.0d, 1.0d, 1.5d, 2.0d, 10.0d, 1_000_000.0d, -1.0d, Double.NaN, null);
    }

    private static boolean isRejected(Double multiplier) {
        return multiplier == null || multiplier.isNaN() || multiplier < 0.0d;
    }

    @ParameterizedTest(name = "T1 with multiplier {0}")
    @MethodSource("multiplierMatrix")
    @DisplayName("T1 never exceeds its 1.5 hard ceiling under any multiplier")
    void t1NeverExceedsCeiling(Double multiplier) {
        if (isRejected(multiplier)) {
            WeightValidationException error = assertThrows(
                    WeightValidationException.class,
                    () -> calculator.compute(Tier.T1, multiplier));
            assertEquals("multiplier", error.field());
            return;
        }
        double effective = calculator.compute(Tier.T1, multiplier);
        assertTrue(effective <= T1_CEILING,
                "T1 effective weight " + effective + " exceeded ceiling " + T1_CEILING
                        + " for multiplier " + multiplier);
        assertTrue(effective >= 0.0d, "T1 effective weight must not be negative");
    }

    @ParameterizedTest(name = "T2 with multiplier {0}")
    @MethodSource("multiplierMatrix")
    @DisplayName("T2 never exceeds its 4.0 hard ceiling under any multiplier")
    void t2NeverExceedsCeiling(Double multiplier) {
        if (isRejected(multiplier)) {
            WeightValidationException error = assertThrows(
                    WeightValidationException.class,
                    () -> calculator.compute(Tier.T2, multiplier));
            assertEquals("multiplier", error.field());
            return;
        }
        double effective = calculator.compute(Tier.T2, multiplier);
        assertTrue(effective <= T2_CEILING,
                "T2 effective weight " + effective + " exceeded ceiling " + T2_CEILING
                        + " for multiplier " + multiplier);
    }

    @ParameterizedTest(name = "T3 with multiplier {0}")
    @MethodSource("multiplierMatrix")
    @DisplayName("T3 never exceeds its 8.0 hard ceiling under any multiplier")
    void t3NeverExceedsCeiling(Double multiplier) {
        if (isRejected(multiplier)) {
            WeightValidationException error = assertThrows(
                    WeightValidationException.class,
                    () -> calculator.compute(Tier.T3, multiplier));
            assertEquals("multiplier", error.field());
            return;
        }
        double effective = calculator.compute(Tier.T3, multiplier);
        assertTrue(effective <= T3_CEILING,
                "T3 effective weight " + effective + " exceeded ceiling " + T3_CEILING
                        + " for multiplier " + multiplier);
    }

    @ParameterizedTest(name = "null tier with multiplier {0}")
    @ValueSource(doubles = {0.0d, 1.0d, 1e6d})
    @DisplayName("A null tier is rejected with the coded validation error")
    void nullTierIsRejected(double multiplier) {
        WeightValidationException error = assertThrows(
                WeightValidationException.class,
                () -> calculator.compute(null, multiplier));
        assertEquals("tier", error.field());
    }

    @Test
    @DisplayName("Infinite multipliers are rejected, not silently clamped")
    void infiniteMultiplierIsRejected() {
        WeightValidationException error = assertThrows(
                WeightValidationException.class,
                () -> calculator.compute(Tier.T1, Double.POSITIVE_INFINITY));
        assertEquals("multiplier", error.field());
    }

    @Test
    @DisplayName("Tier order T3 > T2 > T1 holds at every accepted multiplier")
    void tierOrderHoldsAcrossMatrix() {
        double[] accepted = {0.0d, 1.0d, 1.5d, 2.0d, 10.0d, 1_000_000.0d};
        for (double multiplier : accepted) {
            double t1 = calculator.compute(Tier.T1, multiplier);
            double t2 = calculator.compute(Tier.T2, multiplier);
            double t3 = calculator.compute(Tier.T3, multiplier);
            assertTrue(t3 >= t2, "T3 (" + t3 + ") must not rank below T2 (" + t2
                    + ") at multiplier " + multiplier);
            assertTrue(t2 >= t1, "T2 (" + t2 + ") must not rank below T1 (" + t1
                    + ") at multiplier " + multiplier);
        }
    }

    @Test
    @DisplayName("The same inputs always produce a bit-identical result")
    void computationIsDeterministic() {
        for (Tier tier : Tier.values()) {
            double first = calculator.compute(tier, 1.5d);
            double second = calculator.compute(tier, 1.5d);
            assertEquals(Double.doubleToLongBits(first), Double.doubleToLongBits(second),
                    "Repeated computation for " + tier + " must be bit-identical");
        }
    }

    @Test
    @DisplayName("The tested matrix size is 27 tier/multiplier combinations")
    void matrixSizeIsReported() {
        long matrixSize = Tier.values().length * multiplierMatrix().count();
        assertEquals(27L, matrixSize,
                "Falsification matrix must cover 3 tiers x 9 multipliers");
    }
}
