package com.eneik.factory.weight;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Random;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Property-based falsification of the tier ceiling invariant.
 *
 * <p>This test does not try to confirm that the calculator works. It tries to break it:
 * it feeds adversarial multipliers (negative, zero, fractional, huge, subnormal) and
 * asserts that the declared ceilings survive every one of them. A green run here is a
 * failed falsification attempt, which is the only kind of green this role accepts.
 *
 * <p>The generator is seeded with a fixed constant so the outcome is reproducible on
 * every machine and every run.
 */
class WeightCalculatorPropertyTest {

    /** Fixed seed: the property run must be deterministic, never a flake. */
    private static final long SEED = 20261129223429250L;

    /** Number of adversarial cases per tier. */
    private static final int CASES = 2_000;

    private final WeightCalculator calculator = new WeightCalculator();

    @Test
    @DisplayName("T1 never exceeds its hard ceiling of 1.5 under adversarial multipliers")
    void t1NeverExceedsCeiling() {
        assertCeilingHolds(Tier.T1, 1.5d);
    }

    @Test
    @DisplayName("T2 never exceeds its ceiling of 4.0 under adversarial multipliers")
    void t2NeverExceedsCeiling() {
        assertCeilingHolds(Tier.T2, 4.0d);
    }

    @Test
    @DisplayName("T3 never exceeds its ceiling of 8.0 under adversarial multipliers")
    void t3NeverExceedsCeiling() {
        assertCeilingHolds(Tier.T3, 8.0d);
    }

    @Test
    @DisplayName("effective weight is never negative, even for negative multipliers")
    void effectiveWeightIsNeverNegative() {
        Random random = new Random(SEED);
        for (Tier tier : Tier.values()) {
            for (int i = 0; i < CASES; i++) {
                double multiplier = adversarialMultiplier(random);
                double weight = calculator.effectiveWeight(tier, multiplier);
                assertTrue(weight >= 0.0d,
                        () -> "negative weight " + weight + " for " + tier + " x " + multiplier);
            }
        }
    }

    @Test
    @DisplayName("NaN multiplier degrades to zero instead of propagating")
    void nanMultiplierDegradesToZero() {
        for (Tier tier : Tier.values()) {
            assertEquals(0.0d, calculator.effectiveWeight(tier, Double.NaN), 0.0d);
        }
    }

    @Test
    @DisplayName("T3 outranks T2 outranks T1 for comparable items")
    void tierOrderingIsT3AboveT2AboveT1() {
        // Comparable items: identical multiplier, so only the tier hierarchy decides.
        double multiplier = 1.0d;
        assertTrue(calculator.compare(Tier.T3, multiplier, Tier.T2, multiplier) > 0,
                "T3 must rank above T2");
        assertTrue(calculator.compare(Tier.T2, multiplier, Tier.T1, multiplier) > 0,
                "T2 must rank above T1");
        assertTrue(calculator.compare(Tier.T3, multiplier, Tier.T1, multiplier) > 0,
                "T3 must rank above T1");
    }

    @Test
    @DisplayName("a saturated T1 still cannot outrank an unsaturated T3")
    void saturatedT1CannotOutrankT3() {
        // T1 at an absurd multiplier saturates at 1.5; T3 at a modest one is 5.0.
        assertTrue(calculator.compare(Tier.T1, 1_000_000.0d, Tier.T3, 1.0d) < 0,
                "T1 must never outrank T3, even when saturated");
    }

    private void assertCeilingHolds(Tier tier, double expectedCeiling) {
        assertEquals(expectedCeiling, tier.ceiling(), 0.0d,
                "declared ceiling drifted from the charter");
        Random random = new Random(SEED);
        for (int i = 0; i < CASES; i++) {
            double multiplier = adversarialMultiplier(random);
            double weight = calculator.effectiveWeight(tier, multiplier);
            assertTrue(weight <= expectedCeiling,
                    () -> tier + " exceeded ceiling " + expectedCeiling
                            + " with weight " + weight + " at multiplier " + multiplier);
        }
    }

    /**
     * Produces a multiplier drawn from the adversarial region, not the benign one:
     * negatives, zero, subnormal values, fractions, and values large enough to saturate.
     */
    private double adversarialMultiplier(Random random) {
        switch (random.nextInt(6)) {
            case 0:
                return -random.nextDouble() * 1_000.0d;
            case 1:
                return 0.0d;
            case 2:
                return Double.MIN_VALUE * random.nextDouble();
            case 3:
                return random.nextDouble();
            case 4:
                return random.nextDouble() * 1_000_000.0d;
            default:
                return Double.MAX_VALUE / (1.0d + random.nextDouble());
        }
    }
}
