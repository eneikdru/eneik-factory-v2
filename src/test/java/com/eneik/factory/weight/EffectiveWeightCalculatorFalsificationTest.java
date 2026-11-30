package com.eneik.factory.weight;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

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
 * break the two invariants the brief promises:
 * <ol>
 *   <li>no tier ever exceeds its hard ceiling, for any accepted multiplier;</li>
 *   <li>every unusable multiplier is rejected with the coded validation error,
 *       never silently clamped.</li>
 * </ol>
 *
 * <p>The matrix is deliberately wider than the brief enumerated: it includes
 * the exact ceiling-crossing multipliers, a very large finite value, and the
 * three non-finite / missing shapes.
 */
class EffectiveWeightCalculatorFalsificationTest {

    private final EffectiveWeightCalculator calculator = new EffectiveWeightCalculator();

    /**
     * Accepted multipliers: finite and non-negative. Each is paired with the
     * tier it is applied to so the expected clamped value can be derived from
     * the tier itself rather than re-declared here.
     */
    static Stream<Arguments> acceptedMatrix() {
        double[] multipliers = {0.0d, 1.0d, 1.5d, 2.0d, 10.0d, 1_000_000.0d};
        Stream.Builder<Arguments> builder = Stream.builder();
        for (Tier tier : Tier.values()) {
            for (double multiplier : multipliers) {
                builder.add(Arguments.of(tier, multiplier));
            }
        }
        return builder.build();
    }

    @ParameterizedTest(name = "{0} x {1} never exceeds the tier ceiling")
    @MethodSource("acceptedMatrix")
    @DisplayName("accepted multipliers are clamped at or below the tier ceiling")
    void acceptedMultipliersNeverExceedCeiling(Tier tier, double multiplier) {
        double result = calculator.compute(tier, multiplier);

        double expected = Math.min(tier.baseWeight() * multiplier, tier.ceiling());

        assertTrue(result <= tier.ceiling(),
                () -> "result " + result + " exceeded ceiling " + tier.ceiling() + " for " + tier);
        assertEquals(expected, result, 0.0d,
                () -> "unexpected effective weight for " + tier + " x " + multiplier);
    }

    @Test
    @DisplayName("T1 hard ceiling of 1.5 holds for every accepted multiplier")
    void t1HardCeilingHolds() {
        double[] multipliers = {0.0d, 1.0d, 1.5d, 2.0d, 10.0d, 1_000_000.0d};
        for (double multiplier : multipliers) {
            double result = calculator.compute(Tier.T1, multiplier);
            assertTrue(result <= 1.5d,
                    () -> "T1 exceeded 1.5 at multiplier " + multiplier + ": " + result);
        }
        // The ceiling is actually reachable, not merely an unreachable upper bound.
        assertEquals(1.5d, calculator.compute(Tier.T1, 2.0d), 0.0d);
        assertEquals(1.5d, calculator.compute(Tier.T1, 1_000_000.0d), 0.0d);
    }

    @Test
    @DisplayName("T2 ceiling of 4.0 holds for every accepted multiplier")
    void t2CeilingHolds() {
        double[] multipliers = {0.0d, 1.0d, 1.5d, 2.0d, 10.0d, 1_000_000.0d};
        for (double multiplier : multipliers) {
            double result = calculator.compute(Tier.T2, multiplier);
            assertTrue(result <= 4.0d,
                    () -> "T2 exceeded 4.0 at multiplier " + multiplier + ": " + result);
        }
        assertEquals(4.0d, calculator.compute(Tier.T2, 2.0d), 0.0d);
        assertEquals(4.0d, calculator.compute(Tier.T2, 1_000_000.0d), 0.0d);
    }

    @Test
    @DisplayName("T3 ceiling of 8.0 holds for every accepted multiplier")
    void t3CeilingHolds() {
        double[] multipliers = {0.0d, 1.0d, 1.5d, 2.0d, 10.0d, 1_000_000.0d};
        for (double multiplier : multipliers) {
            double result = calculator.compute(Tier.T3, multiplier);
            assertTrue(result <= 8.0d,
                    () -> "T3 exceeded 8.0 at multiplier " + multiplier + ": " + result);
        }
        assertEquals(8.0d, calculator.compute(Tier.T3, 2.0d), 0.0d);
        assertEquals(8.0d, calculator.compute(Tier.T3, 1_000_000.0d), 0.0d);
    }

    @ParameterizedTest(name = "negative multiplier {0} is rejected")
    @ValueSource(doubles = {-0.0001d, -1.0d, -1_000_000.0d})
    @DisplayName("negative multipliers raise the coded validation error")
    void negativeMultipliersAreRejected(double multiplier) {
        for (Tier tier : Tier.values()) {
            WeightValidationException error = assertThrows(WeightValidationException.class,
                    () -> calculator.compute(tier, multiplier));
            assertEquals("multiplier", error.field());
        }
    }

    @Test
    @DisplayName("NaN multiplier is rejected")
    void nanMultiplierIsRejected() {
        for (Tier tier : Tier.values()) {
            WeightValidationException error = assertThrows(WeightValidationException.class,
                    () -> calculator.compute(tier, Double.NaN));
            assertEquals("multiplier", error.field());
        }
    }

    @Test
    @DisplayName("null multiplier is rejected")
    void nullMultiplierIsRejected() {
        for (Tier tier : Tier.values()) {
            WeightValidationException error = assertThrows(WeightValidationException.class,
                    () -> calculator.compute(tier, null));
            assertEquals("multiplier", error.field());
        }
    }

    @Test
    @DisplayName("infinite multipliers are rejected rather than clamped")
    void infiniteMultipliersAreRejected() {
        for (Tier tier : Tier.values()) {
            assertThrows(WeightValidationException.class,
                    () -> calculator.compute(tier, Double.POSITIVE_INFINITY));
            assertThrows(WeightValidationException.class,
                    () -> calculator.compute(tier, Double.NEGATIVE_INFINITY));
        }
    }

    @Test
    @DisplayName("null tier is rejected")
    void nullTierIsRejected() {
        WeightValidationException error = assertThrows(WeightValidationException.class,
                () -> calculator.compute(null, 1.0d));
        assertEquals("tier", error.field());
    }

    @Test
    @DisplayName("the tested matrix is non-trivial")
    void matrixSizeIsReported() {
        long size = acceptedMatrix().count();
        // 3 tiers x 6 accepted multipliers; guards against a silently emptied matrix.
        assertEquals(18L, size);
    }
}
