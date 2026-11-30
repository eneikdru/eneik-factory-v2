package com.example.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.example.registry.EffectiveWeightResolver.DecisionTerm;
import com.example.registry.EffectiveWeightResolver.EffectiveWeight;
import com.example.registry.EffectiveWeightResolver.ErrorCode;
import com.example.registry.EffectiveWeightResolver.InvalidWeightInputException;
import org.junit.jupiter.api.Test;

class EffectiveWeightResolverTest {

    private static final double EPSILON = 1e-9d;

    private final EffectiveWeightResolver resolver = new EffectiveWeightResolver();

    @Test
    void t3BaseFiveWithMultiplierTwoIsCappedAtEight() {
        EffectiveWeight result = resolver.resolve(WeightTier.T3, 2.0d);
        assertEquals(8.0d, result.value(), EPSILON);
        assertEquals(DecisionTerm.CAP, result.decidedBy());
    }

    @Test
    void t1NeverExceedsHardCeilingUnderAnyAcceptedMultiplier() {
        double[] multipliers = {0.0d, 0.5d, 1.0d, 1.5d, 2.0d, 10.0d, 1_000_000.0d};
        for (double multiplier : multipliers) {
            EffectiveWeight result = resolver.resolve(WeightTier.T1, multiplier);
            assertTrue(result.value() <= 1.5d + EPSILON,
                    "T1 exceeded 1.5 at multiplier " + multiplier + ": " + result.value());
        }
    }

    @Test
    void t1ReportsCapWhenProductWouldExceedCeiling() {
        EffectiveWeight result = resolver.resolve(WeightTier.T1, 2.0d);
        assertEquals(1.5d, result.value(), EPSILON);
        assertEquals(DecisionTerm.CAP, result.decidedBy());
    }

    @Test
    void t1ReportsProductWhenProductStaysUnderCeiling() {
        EffectiveWeight result = resolver.resolve(WeightTier.T1, 1.0d);
        assertEquals(1.0d, result.value(), EPSILON);
        assertEquals(DecisionTerm.PRODUCT, result.decidedBy());
    }

    @Test
    void equalMultipliersKeepStrictTierOrdering() {
        double multiplier = 1.0d;
        double t3 = resolver.resolve(WeightTier.T3, multiplier).value();
        double t2 = resolver.resolve(WeightTier.T2, multiplier).value();
        double t1 = resolver.resolve(WeightTier.T1, multiplier).value();
        assertTrue(t3 > t2, "T3 must exceed T2: " + t3 + " vs " + t2);
        assertTrue(t2 > t1, "T2 must exceed T1: " + t2 + " vs " + t1);
    }

    @Test
    void equalHighMultipliersKeepStrictTierOrderingAtCaps() {
        double multiplier = 100.0d;
        double t3 = resolver.resolve(WeightTier.T3, multiplier).value();
        double t2 = resolver.resolve(WeightTier.T2, multiplier).value();
        double t1 = resolver.resolve(WeightTier.T1, multiplier).value();
        assertTrue(t3 > t2, "T3 cap must exceed T2 cap: " + t3 + " vs " + t2);
        assertTrue(t2 > t1, "T2 cap must exceed T1 cap: " + t2 + " vs " + t1);
    }

    @Test
    void negativeMultiplierIsRejectedWithCodedError() {
        InvalidWeightInputException e = assertThrows(InvalidWeightInputException.class,
                () -> resolver.resolve(WeightTier.T3, -1.0d));
        assertEquals(ErrorCode.MULTIPLIER_NEGATIVE, e.code());
    }

    @Test
    void nanMultiplierIsRejectedWithCodedError() {
        InvalidWeightInputException e = assertThrows(InvalidWeightInputException.class,
                () -> resolver.resolve(WeightTier.T3, Double.NaN));
        assertEquals(ErrorCode.MULTIPLIER_NAN, e.code());
    }

    @Test
    void infiniteMultiplierIsRejectedWithCodedError() {
        InvalidWeightInputException e = assertThrows(InvalidWeightInputException.class,
                () -> resolver.resolve(WeightTier.T3, Double.POSITIVE_INFINITY));
        assertEquals(ErrorCode.MULTIPLIER_INFINITE, e.code());
    }

    @Test
    void nonNumericMultiplierStringIsRejectedWithCodedError() {
        InvalidWeightInputException e = assertThrows(InvalidWeightInputException.class,
                () -> resolver.resolve(WeightTier.T3, "not-a-number"));
        assertEquals(ErrorCode.MULTIPLIER_NOT_NUMERIC, e.code());
    }

    @Test
    void nullMultiplierStringIsRejectedWithCodedError() {
        InvalidWeightInputException e = assertThrows(InvalidWeightInputException.class,
                () -> resolver.resolve(WeightTier.T3, (String) null));
        assertEquals(ErrorCode.MULTIPLIER_NOT_NUMERIC, e.code());
    }

    @Test
    void numericStringMultiplierIsAccepted() {
        EffectiveWeight result = resolver.resolve(WeightTier.T3, "2.0");
        assertEquals(8.0d, result.value(), EPSILON);
        assertEquals(DecisionTerm.CAP, result.decidedBy());
    }
}
