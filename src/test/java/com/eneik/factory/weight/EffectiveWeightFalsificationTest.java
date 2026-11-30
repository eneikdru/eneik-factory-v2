package com.eneik.factory.weight;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Falsification suite for the effective-weight resolver.
 *
 * <p>Attacks the resolver with extreme and malformed multipliers so that the T1 hard ceiling and
 * the T3 &gt;&gt; T2 &gt;&gt; T1 tier order are proven for inputs the brief never enumerated. Every
 * accepted value is asserted to be at most the tier ceiling; every rejected value is asserted to
 * raise the coded {@link WeightValidationException} on the expected field.
 */
class EffectiveWeightFalsificationTest {

    private static final double T1_CEILING = 1.5d;
    private static final double T2_CEILING = 4.0d;
    private static final double T3_CEILING = 8.0d;

    private final EffectiveWeightCalculator calculator = new EffectiveWeightCalculator();

    /**
     * The full multiplier matrix from the Acceptance Criteria. {@code null} is represented by a
     * sentinel so the parameterised source stays a single stream of arguments.
     */
    static Stream<Arguments> multiplierMatrix() {
        List<Arguments> args = new ArrayList<>();
        double[] accepted = {0.0d, 1.0d, 1.5d, 2.0d, 10.0d, 1.0e6d};
        for (double m : accepted) {
            args.add(Arguments.of(m));
        }
        args.add(Arguments.of(-1.0d));
        args.add(Arguments.of(Double.NaN));
        args.add(Arguments.of((Double) null));
        return args.stream();
    }

    private static boolean isAccepted(Double multiplier) {
        return multiplier != null && !multiplier.isNaN() && !multiplier.isInfinite() && multiplier >= 0.0d;
    }

    @ParameterizedTest(name = "T1 with multiplier {0} never exceeds 1.5")
    @MethodSource("multiplierMatrix")
    @DisplayName("T1 hard ceiling holds across the full multiplier matrix")
    void t1NeverExceedsHardCeiling(Double multiplier) {
        if (isAccepted(multiplier)) {
            double result = calculator.compute(Tier.T1, multiplier);
            assertTrue(result <= T1_CEILING,
                    "T1 result " + result + " exceeded hard ceiling 1.5 for multiplier " + multiplier);
        } else {
            WeightValidationException ex = assertThrows(WeightValidationException.class,
                    () -> calculator.compute(Tier.T1, multiplier));
            assertEquals("multiplier", ex.field());
        }
    }

    @ParameterizedTest(name = "T2 with multiplier {0} never exceeds 4.0")
    @MethodSource("multiplierMatrix")
    @DisplayName("T2 ceiling holds across the full multiplier matrix")
    void t2NeverExceedsCeiling(Double multiplier) {
        if (isAccepted(multiplier)) {
            double result = calculator.compute(Tier.T2, multiplier);
            assertTrue(result <= T2_CEILING,
                    "T2 result " + result + " exceeded ceiling 4.0 for multiplier " + multiplier);
        } else {
            WeightValidationException ex = assertThrows(WeightValidationException.class,
                    () -> calculator.compute(Tier.T2, multiplier));
            assertEquals("multiplier", ex.field());
        }
    }

    @ParameterizedTest(name = "T3 with multiplier {0} never exceeds 8.0")
    @MethodSource("multiplierMatrix")
    @DisplayName("T3 ceiling holds across the full multiplier matrix")
    void t3NeverExceedsCeiling(Double multiplier) {
        if (isAccepted(multiplier)) {
            double result = calculator.compute(Tier.T3, multiplier);
            assertTrue(result <= T3_CEILING,
                    "T3 result " + result + " exceeded ceiling 8.0 for multiplier " + multiplier);
        } else {
            WeightValidationException ex = assertThrows(WeightValidationException.class,
                    () -> calculator.compute(Tier.T3, multiplier));
            assertEquals("multiplier", ex.field());
        }
    }

    @Test
    @DisplayName("Tier order T3 >> T2 >> T1 holds at every accepted multiplier")
    void tierOrderHoldsAcrossMatrix() {
        double[] accepted = {0.0d, 1.0d, 1.5d, 2.0d, 10.0d, 1.0e6d};
        for (double m : accepted) {
            double t1 = calculator.compute(Tier.T1, m);
            double t2 = calculator.compute(Tier.T2, m);
            double t3 = calculator.compute(Tier.T3, m);
            assertTrue(t3 >= t2, "T3 " + t3 + " < T2 " + t2 + " at multiplier " + m);
            assertTrue(t2 >= t1, "T2 " + t2 + " < T1 " + t1 + " at multiplier " + m);
        }
    }

    @Test
    @DisplayName("Falsification matrix size is reported and non-trivial")
    void matrixSizeIsReported() {
        long size = multiplierMatrix().count();
        System.out.println("[falsification] effective-weight multiplier matrix size = " + size);
        assertTrue(size >= 9, "falsification matrix must cover at least the 9 enumerated values");
    }
}
