package com.eneik.factory.weight;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

class EffectiveWeightCalculatorTest {

    /**
     * The falsification matrix: every value the brief enumerates, plus the
     * boundary values around each tier ceiling. Kept as a single source so the
     * tested matrix size can be reported rather than guessed.
     */
    private static final List<Double> MULTIPLIER_MATRIX = List.of(
            0.0d,
            1.0d,
            1.5d,
            2.0d,
            10.0d,
            1.0e6d,
            -1.0d,
            Double.NaN,
            Double.POSITIVE_INFINITY,
            Double.NEGATIVE_INFINITY);

    private final EffectiveWeightCalculator calculator = new EffectiveWeightCalculator();

    static Stream<Arguments> acceptedMultipliers() {
        List<Arguments> cases = new ArrayList<>();
        for (Tier tier : Tier.values()) {
            for (Double multiplier : MULTIPLIER_MATRIX) {
                if (multiplier != null && !multiplier.isNaN()
                        && !multiplier.isInfinite() && multiplier >= 0.0d) {
                    cases.add(Arguments.of(tier, multiplier));
                }
            }
        }
        return cases.stream();
    }

    static Stream<Arguments> rejectedMultipliers() {
        List<Arguments> cases = new ArrayList<>();
        for (Tier tier : Tier.values()) {
            cases.add(Arguments.of(tier, -1.0d));
            cases.add(Arguments.of(tier, Double.NaN));
            cases.add(Arguments.of(tier, Double.POSITIVE_INFINITY));
            cases.add(Arguments.of(tier, Double.NEGATIVE_INFINITY));
            cases.add(Arguments.of(tier, null));
        }
        return cases.stream();
    }

    @ParameterizedTest(name = "{0} x {1} stays within ceiling")
    @MethodSource("acceptedMultipliers")
    void acceptedMultiplierNeverExceedsTierCeiling(Tier tier, double multiplier) {
        double result = calculator.compute(tier, multiplier);
        assertTrue(result <= tier.ceiling(),
                () -> tier + " x " + multiplier + " produced " + result
                        + " above ceiling " + tier.ceiling());
        assertTrue(result >= 0.0d,
                () -> tier + " x " + multiplier + " produced a negative weight " + result);
    }

    @ParameterizedTest(name = "{0} x {1} raises typed validation error")
    @MethodSource("rejectedMultipliers")
    void rejectedMultiplierRaisesTypedValidationError(Tier tier, Double multiplier) {
        WeightValidationException ex = assertThrows(WeightValidationException.class,
                () -> calculator.compute(tier, multiplier));
        assertEquals("multiplier", ex.field());
    }

    @Test
    void t1CeilingHoldsAcrossTheWholeMatrix() {
        for (Double multiplier : MULTIPLIER_MATRIX) {
            if (multiplier == null || multiplier.isNaN() || multiplier.isInfinite()
                    || multiplier < 0.0d) {
                continue;
            }
            double result = calculator.compute(Tier.T1, multiplier);
            assertTrue(result <= 1.5d, "T1 x " + multiplier + " = " + result + " exceeds 1.5");
        }
    }

    @Test
    void tierOrderIsPreservedForEveryAcceptedMultiplier() {
        for (Double multiplier : MULTIPLIER_MATRIX) {
            if (multiplier == null || multiplier.isNaN() || multiplier.isInfinite()
                    || multiplier < 0.0d) {
                continue;
            }
            double t1 = calculator.compute(Tier.T1, multiplier);
            double t2 = calculator.compute(Tier.T2, multiplier);
            double t3 = calculator.compute(Tier.T3, multiplier);
            assertTrue(t1 <= t2, "T1 must not outrank T2 at multiplier " + multiplier);
            assertTrue(t2 <= t3, "T2 must not outrank T3 at multiplier " + multiplier);
        }
    }

    @Test
    void testedMatrixSizeIsReported() {
        long accepted = acceptedMultipliers().count();
        long rejected = rejectedMultipliers().count();
        assertTrue(accepted > 0L, "accepted matrix must not be empty");
        assertTrue(rejected > 0L, "rejected matrix must not be empty");
        System.out.println("EffectiveWeight falsification matrix: "
                + accepted + " accepted cases, " + rejected + " rejected cases, "
                + (accepted + rejected) + " total");
    }

    @Test
    void t3WithLargeMultiplierIsClampedToCeiling() {
        assertEquals(8.0d, calculator.compute(Tier.T3, 10.0d), 0.0d);
    }

    @Test
    void t1NeverExceedsHardCeilingEvenWithHugeMultiplier() {
        assertEquals(1.5d, calculator.compute(Tier.T1, 1.0e9d), 0.0d);
    }

    @Test
    void t2IsClampedToItsOwnCeiling() {
        assertEquals(4.0d, calculator.compute(Tier.T2, 100.0d), 0.0d);
    }

    @Test
    void belowCeilingReturnsRawProduct() {
        assertEquals(2.5d, calculator.compute(Tier.T2, 1.0d), 0.0d);
        assertEquals(5.0d, calculator.compute(Tier.T3, 1.0d), 0.0d);
        assertEquals(1.0d, calculator.compute(Tier.T1, 1.0d), 0.0d);
    }

    @Test
    void zeroMultiplierYieldsZero() {
        assertEquals(0.0d, calculator.compute(Tier.T3, 0.0d), 0.0d);
    }

    @Test
    void negativeMultiplierRaisesTypedValidationError() {
        WeightValidationException ex =
                assertThrows(WeightValidationException.class, () -> calculator.compute(Tier.T3, -1.0d));
        assertEquals("multiplier", ex.field());
    }

    @Test
    void missingMultiplierRaisesTypedValidationError() {
        WeightValidationException ex =
                assertThrows(WeightValidationException.class, () -> calculator.compute(Tier.T3, null));
        assertEquals("multiplier", ex.field());
    }

    @Test
    void missingTierRaisesTypedValidationError() {
        WeightValidationException ex =
                assertThrows(WeightValidationException.class, () -> calculator.compute(null, 1.0d));
        assertEquals("tier", ex.field());
    }

    @Test
    void nonFiniteMultiplierRaisesTypedValidationError() {
        assertThrows(WeightValidationException.class, () -> calculator.compute(Tier.T3, Double.NaN));
        assertThrows(WeightValidationException.class,
                () -> calculator.compute(Tier.T3, Double.POSITIVE_INFINITY));
    }

    @Test
    void repeatedComputationIsBitIdentical() {
        double first = calculator.compute(Tier.T3, 10.0d);
        double second = calculator.compute(Tier.T3, 10.0d);
        assertEquals(Double.doubleToLongBits(first), Double.doubleToLongBits(second));

        double firstRaw = calculator.compute(Tier.T2, 1.3d);
        double secondRaw = calculator.compute(Tier.T2, 1.3d);
        assertEquals(Double.doubleToLongBits(firstRaw), Double.doubleToLongBits(secondRaw));
    }
}
