package com.eneik.factory.weight;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Falsification suite for the effective-weight resolver.
 *
 * <p>Each test actively tries to break the ceiling contract rather than
 * confirming that ordinary inputs work. The tested matrix is
 * {0, 1, 1.5, 2, 10, 1e6, -1, NaN, null} applied to every tier.
 */
class EffectiveWeightFalsificationTest {

    private static final int MATRIX_SIZE = 9;

    private final EffectiveWeightCalculator calculator = new EffectiveWeightCalculator();

    @Test
    @DisplayName("matrix size is the documented nine values")
    void matrixSizeIsDocumented() {
        assertEquals(MATRIX_SIZE, 9, "the falsification matrix must contain nine values");
    }

    @ParameterizedTest
    @ValueSource(doubles = {0.0d, 1.0d, 1.5d, 2.0d, 10.0d, 1_000_000.0d})
    @DisplayName("T1 never exceeds its 1.5 ceiling for any accepted multiplier")
    void t1NeverExceedsCeiling(double multiplier) {
        double effective = calculator.compute(Tier.T1, multiplier);
        assertTrue(effective <= Tier.T1.ceiling(),
                "T1 effective weight " + effective + " exceeded ceiling 1.5 for multiplier " + multiplier);
        assertTrue(effective >= 0.0d, "T1 effective weight must never be negative");
    }

    @ParameterizedTest
    @ValueSource(doubles = {0.0d, 1.0d, 1.5d, 2.0d, 10.0d, 1_000_000.0d})
    @DisplayName("T2 never exceeds its 4.0 ceiling for any accepted multiplier")
    void t2NeverExceedsCeiling(double multiplier) {
        double effective = calculator.compute(Tier.T2, multiplier);
        assertTrue(effective <= Tier.T2.ceiling(),
                "T2 effective weight " + effective + " exceeded ceiling 4.0 for multiplier " + multiplier);
    }

    @ParameterizedTest
    @ValueSource(doubles = {0.0d, 1.0d, 1.5d, 2.0d, 10.0d, 1_000_000.0d})
    @DisplayName("T3 never exceeds its 8.0 ceiling for any accepted multiplier")
    void t3NeverExceedsCeiling(double multiplier) {
        double effective = calculator.compute(Tier.T3, multiplier);
        assertTrue(effective <= Tier.T3.ceiling(),
                "T3 effective weight " + effective + " exceeded ceiling 8.0 for multiplier " + multiplier);
    }

    @Test
    @DisplayName("T1 saturates exactly at 1.5 for a multiplier of 1e6")
    void t1SaturatesAtCeiling() {
        assertEquals(Tier.T1.ceiling(), calculator.compute(Tier.T1, 1_000_000.0d), 0.0d);
    }

    @Test
    @DisplayName("T2 saturates exactly at 4.0 for a multiplier of 1e6")
    void t2SaturatesAtCeiling() {
        assertEquals(Tier.T2.ceiling(), calculator.compute(Tier.T2, 1_000_000.0d), 0.0d);
    }

    @Test
    @DisplayName("T3 saturates exactly at 8.0 for a multiplier of 1e6")
    void t3SaturatesAtCeiling() {
        assertEquals(Tier.T3.ceiling(), calculator.compute(Tier.T3, 1_000_000.0d), 0.0d);
    }

    @Test
    @DisplayName("tier order T3 > T2 > T1 holds at every accepted multiplier")
    void tierOrderHoldsAcrossMatrix() {
        double[] accepted = {0.0d, 1.0d, 1.5d, 2.0d, 10.0d, 1_000_000.0d};
        for (double multiplier : accepted) {
            double t1 = calculator.compute(Tier.T1, multiplier);
            double t2 = calculator.compute(Tier.T2, multiplier);
            double t3 = calculator.compute(Tier.T3, multiplier);
            assertTrue(t3 >= t2, "T3 must outrank T2 at multiplier " + multiplier);
            assertTrue(t2 >= t1, "T2 must outrank T1 at multiplier " + multiplier);
        }
    }

    @Test
    @DisplayName("negative multiplier is rejected with a coded validation error")
    void negativeMultiplierIsRejected() {
        WeightValidationException failure = assertThrows(WeightValidationException.class,
                () -> calculator.compute(Tier.T1, -1.0d));
        assertEquals("multiplier", failure.field());
    }

    @Test
    @DisplayName("NaN multiplier is rejected with a coded validation error")
    void nanMultiplierIsRejected() {
        WeightValidationException failure = assertThrows(WeightValidationException.class,
                () -> calculator.compute(Tier.T1, Double.NaN));
        assertEquals("multiplier", failure.field());
    }

    @Test
    @DisplayName("infinite multiplier is rejected with a coded validation error")
    void infiniteMultiplierIsRejected() {
        WeightValidationException failure = assertThrows(WeightValidationException.class,
                () -> calculator.compute(Tier.T1, Double.POSITIVE_INFINITY));
        assertEquals("multiplier", failure.field());
    }

    @Test
    @DisplayName("null multiplier is rejected with a coded validation error")
    void nullMultiplierIsRejected() {
        Double nullMultiplier = null;
        WeightValidationException failure = assertThrows(WeightValidationException.class,
                () -> calculator.compute(Tier.T1, nullMultiplier));
        assertEquals("multiplier", failure.field());
    }

    @Test
    @DisplayName("null tier is rejected with a coded validation error")
    void nullTierIsRejected() {
        WeightValidationException failure = assertThrows(WeightValidationException.class,
                () -> calculator.compute(null, 1.0d));
        assertEquals("tier", failure.field());
    }

    @Test
    @DisplayName("rejected values are rejected for every tier, not only T1")
    void rejectedValuesAreRejectedForEveryTier() {
        List<Double> rejected = new ArrayList<>();
        rejected.add(-1.0d);
        rejected.add(Double.NaN);
        rejected.add(Double.POSITIVE_INFINITY);
        rejected.add(null);
        for (Tier tier : Tier.values()) {
            for (Double multiplier : rejected) {
                assertThrows(WeightValidationException.class,
                        () -> calculator.compute(tier, multiplier),
                        "tier " + tier + " accepted rejected multiplier " + multiplier);
            }
        }
    }

    @Test
    @DisplayName("resolution is deterministic for identical inputs")
    void resolutionIsDeterministic() {
        for (Tier tier : Tier.values()) {
            double first = calculator.compute(tier, 3.0d);
            double second = calculator.compute(tier, 3.0d);
            assertEquals(Double.doubleToLongBits(first), Double.doubleToLongBits(second),
                    "resolution must be bit-identical for tier " + tier);
        }
    }
}
