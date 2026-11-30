package com.eneik.factory.weight;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Random;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Property-based falsification of the tier ceiling invariant.
 *
 * <p>Popper D008: the goal is not to confirm that the calculator works, but to
 * actively search for an input that breaks the ceiling. The generator below is
 * seeded so every run is reproducible; a failure is a real defect, never a flake.
 */
class EffectiveWeightCalculatorPropertyTest {

    private static final long SEED = 20261129L;
    private static final int CASES = 5_000;
    private static final double EPSILON = 1e-9d;

    private final EffectiveWeightCalculator calculator = new EffectiveWeightCalculator();

    @Test
    @DisplayName("T1 never exceeds 1.5 under adversarial multipliers")
    void t1NeverExceedsCeiling() {
        assertCeilingHolds(Tier.T1, 1.5d);
    }

    @Test
    @DisplayName("T2 never exceeds 4.0 under adversarial multipliers")
    void t2NeverExceedsCeiling() {
        assertCeilingHolds(Tier.T2, 4.0d);
    }

    @Test
    @DisplayName("T3 never exceeds 8.0 under adversarial multipliers")
    void t3NeverExceedsCeiling() {
        assertCeilingHolds(Tier.T3, 8.0d);
    }

    @Test
    @DisplayName("tier hierarchy is strictly ordered: T3 > T2 > T1 at base weight")
    void tierHierarchyIsStrictlyOrdered() {
        assertThat(Tier.T3.baseWeight()).isGreaterThan(Tier.T2.baseWeight());
        assertThat(Tier.T2.baseWeight()).isGreaterThan(Tier.T1.baseWeight());
        assertThat(Tier.T3.ceiling()).isGreaterThan(Tier.T2.ceiling());
        assertThat(Tier.T2.ceiling()).isGreaterThan(Tier.T1.ceiling());
    }

    @Test
    @DisplayName("a multiplier of zero yields zero, never a negative weight")
    void zeroMultiplierYieldsZero() {
        for (Tier tier : Tier.values()) {
            assertThat(calculator.compute(tier, 0.0d)).isEqualTo(0.0d);
        }
    }

    @Test
    @DisplayName("a multiplier of one yields exactly the base weight")
    void unitMultiplierYieldsBaseWeight() {
        for (Tier tier : Tier.values()) {
            assertThat(calculator.compute(tier, 1.0d)).isCloseTo(tier.baseWeight(), org.assertj.core.data.Offset.offset(EPSILON));
        }
    }

    @Test
    @DisplayName("the same inputs always produce a bit-identical result")
    void computationIsDeterministic() {
        Random random = new Random(SEED);
        for (int i = 0; i < 500; i++) {
            Tier tier = Tier.values()[random.nextInt(Tier.values().length)];
            double multiplier = random.nextDouble() * 100.0d;
            double first = calculator.compute(tier, multiplier);
            double second = calculator.compute(tier, multiplier);
            assertThat(Double.doubleToLongBits(first)).isEqualTo(Double.doubleToLongBits(second));
        }
    }

    @Test
    @DisplayName("negative, NaN and infinite multipliers are rejected with a typed error")
    void invalidMultipliersAreRejected() {
        for (Tier tier : Tier.values()) {
            assertThatThrownBy(() -> calculator.compute(tier, -0.0001d))
                    .isInstanceOf(WeightValidationException.class);
            assertThatThrownBy(() -> calculator.compute(tier, Double.NaN))
                    .isInstanceOf(WeightValidationException.class);
            assertThatThrownBy(() -> calculator.compute(tier, Double.POSITIVE_INFINITY))
                    .isInstanceOf(WeightValidationException.class);
            assertThatThrownBy(() -> calculator.compute(tier, null))
                    .isInstanceOf(WeightValidationException.class);
        }
        assertThatThrownBy(() -> calculator.compute(null, 1.0d))
                .isInstanceOf(WeightValidationException.class);
    }

    private void assertCeilingHolds(Tier tier, double expectedCeiling) {
        assertThat(tier.ceiling()).isCloseTo(expectedCeiling, org.assertj.core.data.Offset.offset(EPSILON));

        Random random = new Random(SEED);
        for (int i = 0; i < CASES; i++) {
            double multiplier = adversarialMultiplier(random);
            double effective = calculator.compute(tier, multiplier);

            assertThat(effective)
                    .as("tier=%s multiplier=%s", tier, multiplier)
                    .isLessThanOrEqualTo(expectedCeiling + EPSILON);
            assertThat(effective)
                    .as("tier=%s multiplier=%s must not be negative", tier, multiplier)
                    .isGreaterThanOrEqualTo(0.0d);
        }
    }

    /**
     * Produces multipliers that are hostile to a naive implementation: very large
     * values, values just below and above the ceiling ratio, sub-normal values and
     * exact boundary ratios.
     */
    private double adversarialMultiplier(Random random) {
        int bucket = random.nextInt(6);
        switch (bucket) {
            case 0:
                return random.nextDouble() * 1_000_000.0d;
            case 1:
                return Double.MAX_VALUE / 1_000_000.0d;
            case 2:
                return random.nextDouble();
            case 3:
                return 1.0d + random.nextDouble() * 10.0d;
            case 4:
                return Double.MIN_VALUE;
            default:
                return random.nextDouble() * 100.0d;
        }
    }
}
