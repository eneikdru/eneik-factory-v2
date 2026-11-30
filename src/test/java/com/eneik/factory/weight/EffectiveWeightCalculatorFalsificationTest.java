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
 * <p>This suite does not try to confirm that the calculator works. It tries to
 * break the two invariants the brief states:
 * <ol>
 *   <li>no tier ever exceeds its hard ceiling, for any multiplier;</li>
 *   <li>every unusable multiplier produces a coded validation error, never a
 *       silent clamp and never a NaN/Infinity leaking into a weight.</li>
 * </ol>
 *
 * <p>The multiplier matrix deliberately includes values the brief never
 * enumerated: {@code 1e6}, {@code Double.MAX_VALUE}, {@code +Infinity},
 * {@code -Infinity}, {@code NaN}, {@code -0.0} and {@code null}.
 */
class EffectiveWeightCalculatorFalsificationTest {

    private final EffectiveWeightCalculator calculator = new EffectiveWeightCalculator();

    /**
     * The accepted multiplier matrix. Every value here is a legal input and
     * must resolve to a weight at or below the tier ceiling.
     */
    static Stream<Double> acceptedMultipliers() {
        return Stream.of(
                0.0d,
                1.0d,
                1.5d,
                2.0d,
                10.0d,
                1e6d,
                Double.MAX_VALUE,
                -0.0d);
    }

    /**
     * The rejected multiplier matrix. Every value here is unusable input and
     * must raise a {@link WeightValidationException} naming the field.
     */
    static Stream<Double> rejectedMultipliers() {
        return Stream.of(
                -1.0d,
                -0.0001d,
                -1e6d,
                Double.NEGATIVE_INFINITY,
                Double.POSITIVE_INFINITY,
                Double.NaN);
    }

    @ParameterizedTest(name = "T1 with multiplier {0} never exceeds 1.5")
    @MethodSource("acceptedMultipliers")
    @DisplayName("T1 hard ceiling holds for every accepted multiplier")
    void t1NeverExceedsHardCeiling(double multiplier) {
        double effective = calculator.compute(Tier.T1, multiplier);

        assertTrue(effective <= Tier.T1.ceiling(),
                "T1 effective weight " + effective + " exceeded hard ceiling 1.5 for multiplier " + multiplier);
        assertTrue(effective >= 0.0d,
                "T1 effective weight must never be negative, got " + effective);
    }

    @ParameterizedTest(name = "T2 with multiplier {0} never exceeds 4.0")
    @MethodSource("acceptedMultipliers")
    @DisplayName("T2 ceiling holds for every accepted multiplier")
    void t2NeverExceedsCeiling(double multiplier) {
        double effective = calculator.compute(Tier.T2, multiplier);

        assertTrue(effective <= Tier.T2.ceiling(),
                "T2 effective weight " + effective + " exceeded ceiling 4.0 for multiplier " + multiplier);
        assertTrue(effective >= 0.0d,
                "T2 effective weight must never be negative, got " + effective);
    }

    @ParameterizedTest(name = "T3 with multiplier {0} never exceeds 8.0")
    @MethodSource("acceptedMultipliers")
    @DisplayName("T3 ceiling holds for every accepted multiplier")
    void t3NeverExceedsCeiling(double multiplier) {
        double effective = calculator.compute(Tier.T3, multiplier);

        assertTrue(effective <= Tier.T3.ceiling(),
                "T3 effective weight " + effective + " exceeded ceiling 8.0 for multiplier " + multiplier);
        assertTrue(effective >= 0.0d,
                "T3 effective weight must never be negative, got " + effective);
    }

    @ParameterizedTest(name = "rejected multiplier {0} raises a coded validation error")
    @MethodSource("rejectedMultipliers")
    @DisplayName("every unusable multiplier is rejected with a coded error")
    void rejectedMultiplierRaisesCodedError(double multiplier) {
        for (Tier tier : Tier.values()) {
            WeightValidationException error = assertThrows(
                    WeightValidationException.class,
                    () -> calculator.compute(tier, multiplier),
                    "tier " + tier + " accepted unusable multiplier " + multiplier);

            assertEquals("multiplier", error.field(),
                    "validation error must name the multiplier field");
            assertTrue(error.getMessage() != null && !error.getMessage().isBlank(),
                    "validation error must carry a message");
        }
    }

    @Test
    @DisplayName("null multiplier is rejected with a coded error for every tier")
    void nullMultiplierRaisesCodedError() {
        for (Tier tier : Tier.values()) {
            WeightValidationException error = assertThrows(
                    WeightValidationException.class,
                    () -> calculator.compute(tier, null),
                    "tier " + tier + " accepted a null multiplier");

            assertEquals("multiplier", error.field());
        }
    }

    @Test
    @DisplayName("null tier is rejected with a coded error")
    void nullTierRaisesCodedError() {
        WeightValidationException error = assertThrows(
                WeightValidationException.class,
                () -> calculator.compute(null, 1.0d));

        assertEquals("tier", error.field());
    }

    @ParameterizedTest(name = "multiplier {0} is clamped exactly at the T1 ceiling")
    @ValueSource(doubles = {1.5d, 2.0d, 10.0d, 1e6d, Double.MAX_VALUE})
    @DisplayName("T1 saturates exactly at 1.5, never above")
    void t1SaturatesExactlyAtCeiling(double multiplier) {
        // 1.0 * 1.5 == 1.5 exactly in IEEE-754, so exact equality is safe here.
        assertEquals(1.5d, calculator.compute(Tier.T1, multiplier), 0.0d,
                "T1 must saturate at exactly 1.5 for multiplier " + multiplier);
    }

    @Test
    @DisplayName("tier order T3 > T2 > T1 holds at every accepted multiplier")
    void tierOrderHoldsAcrossMatrix() {
        acceptedMultipliers().forEach(multiplier -> {
            double t1 = calculator.compute(Tier.T1, multiplier);
            double t2 = calculator.compute(Tier.T2, multiplier);
            double t3 = calculator.compute(Tier.T3, multiplier);

            assertTrue(t3 >= t2,
                    "T3 (" + t3 + ") must not rank below T2 (" + t2 + ") at multiplier " + multiplier);
            assertTrue(t2 >= t1,
                    "T2 (" + t2 + ") must not rank below T1 (" + t1 + ") at multiplier " + multiplier);
        });
    }

    @Test
    @DisplayName("resolution is deterministic: identical inputs give bit-identical results")
    void resolutionIsDeterministic() {
        for (Tier tier : Tier.values()) {
            for (double multiplier : new double[] {0.0d, 1.0d, 1.5d, 2.0d, 10.0d, 1e6d}) {
                double first = calculator.compute(tier, multiplier);
                double second = calculator.compute(tier, multiplier);

                assertEquals(Double.doubleToLongBits(first), Double.doubleToLongBits(second),
                        "non-deterministic result for " + tier + " at multiplier " + multiplier);
            }
        }
    }

    @Test
    @DisplayName("the tested matrix is non-trivial and its size is reported")
    void matrixSizeIsReported() {
        long accepted = acceptedMultipliers().count();
        long rejected = rejectedMultipliers().count();
        long tiers = Tier.values().length;

        // 8 accepted + 6 rejected multipliers, plus null multiplier and null tier,
        // exercised across 3 tiers.
        long totalCases = (accepted + rejected + 1L) * tiers + 1L;

        assertTrue(accepted >= 8, "accepted matrix must cover at least 8 values, got " + accepted);
        assertTrue(rejected >= 6, "rejected matrix must cover at least 6 values, got " + rejected);
        assertTrue(totalCases >= 40,
                "falsification matrix must exercise at least 40 cases, got " + totalCases);
    }
}
