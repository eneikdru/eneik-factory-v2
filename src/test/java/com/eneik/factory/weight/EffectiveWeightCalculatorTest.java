package com.eneik.factory.weight;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Random;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/**
 * Falsification tests for {@link EffectiveWeightCalculator}.
 *
 * <p>Acceptance criterion under test: under adversarial multipliers, T1 never
 * exceeds 1.5, T2 never exceeds 4.0 and T3 never exceeds 8.0.
 *
 * <p>All randomized cases use a fixed seed so the outcome is reproducible.
 */
class EffectiveWeightCalculatorTest {

    private static final long SEED = 20261129223429250L;
    private static final int ADVERSARIAL_CASES = 5_000;

    private final EffectiveWeightCalculator calculator = new EffectiveWeightCalculator();

    @ParameterizedTest
    @EnumSource(Tier.class)
    @DisplayName("effective weight never exceeds the tier ceiling under adversarial multipliers")
    void neverExceedsCeilingUnderAdversarialMultipliers(Tier tier) {
        Random random = new Random(SEED);
        double ceiling = tier.ceiling();

        for (int i = 0; i < ADVERSARIAL_CASES; i++) {
            double multiplier = adversarialMultiplier(random);
            double effective = calculator.compute(tier, multiplier);

            assertTrue(
                    effective <= ceiling,
                    () -> "tier " + tier + " produced " + effective
                            + " above ceiling " + ceiling + " for multiplier " + multiplier);
            assertTrue(
                    effective >= 0.0d,
                    () -> "tier " + tier + " produced a negative weight " + effective);
        }
    }

    @Test
    @DisplayName("T1 is hard-capped at 1.5")
    void t1IsHardCappedAtOnePointFive() {
        assertEquals(1.5d, calculator.compute(Tier.T1, 1_000_000.0d), 1e-9);
        assertEquals(1.5d, calculator.compute(Tier.T1, Double.MAX_VALUE), 1e-9);
    }

    @Test
    @DisplayName("T2 is hard-capped at 4.0")
    void t2IsHardCappedAtFour() {
        assertEquals(4.0d, calculator.compute(Tier.T2, 1_000_000.0d), 1e-9);
        assertEquals(4.0d, calculator.compute(Tier.T2, Double.MAX_VALUE), 1e-9);
    }

    @Test
    @DisplayName("T3 is hard-capped at 8.0")
    void t3IsHardCappedAtEight() {
        assertEquals(8.0d, calculator.compute(Tier.T3, 1_000_000.0d), 1e-9);
        assertEquals(8.0d, calculator.compute(Tier.T3, Double.MAX_VALUE), 1e-9);
    }

    @Test
    @DisplayName("a zero multiplier yields zero weight for every tier")
    void zeroMultiplierYieldsZero() {
        for (Tier tier : Tier.values()) {
            assertEquals(0.0d, calculator.compute(tier, 0.0d), 1e-9);
        }
    }

    @Test
    @DisplayName("a null tier is rejected")
    void nullTierIsRejected() {
        assertThrows(WeightValidationException.class, () -> calculator.compute(null, 1.0d));
    }

    @Test
    @DisplayName("a null multiplier is rejected")
    void nullMultiplierIsRejected() {
        assertThrows(WeightValidationException.class, () -> calculator.compute(Tier.T1, null));
    }

    @Test
    @DisplayName("a negative multiplier is rejected")
    void negativeMultiplierIsRejected() {
        assertThrows(WeightValidationException.class, () -> calculator.compute(Tier.T2, -0.5d));
    }

    @Test
    @DisplayName("a NaN multiplier is rejected")
    void nanMultiplierIsRejected() {
        assertThrows(WeightValidationException.class, () -> calculator.compute(Tier.T3, Double.NaN));
    }

    @Test
    @DisplayName("an infinite multiplier is rejected")
    void infiniteMultiplierIsRejected() {
        assertThrows(WeightValidationException.class, () -> calculator.compute(Tier.T3, Double.POSITIVE_INFINITY));
    }

    @Test
    @DisplayName("the same inputs always produce a bit-identical result")
    void computationIsDeterministic() {
        Random random = new Random(SEED);
        for (int i = 0; i < 1_000; i++) {
            double multiplier = adversarialMultiplier(random);
            for (Tier tier : Tier.values()) {
                double first = calculator.compute(tier, multiplier);
                double second = calculator.compute(tier, multiplier);
                assertEquals(
                        Double.doubleToLongBits(first),
                        Double.doubleToLongBits(second),
                        "non-deterministic result for tier " + tier + " and multiplier " + multiplier);
            }
        }
    }

    /**
     * Produces a multiplier that stresses the ceiling: a mix of tiny values,
     * values around the natural ceiling boundary, and very large values.
     */
    private static double adversarialMultiplier(Random random) {
        int bucket = random.nextInt(4);
        switch (bucket) {
            case 0:
                return random.nextDouble() * 0.001d;
            case 1:
                return random.nextDouble() * 10.0d;
            case 2:
                return random.nextDouble() * 1_000.0d;
            default:
                return random.nextDouble() * 1_000_000.0d;
        }
    }
}
