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
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Falsification suite for {@link EffectiveWeightCalculator}.
 *
 * <p>This suite does not try to confirm that the calculator works. It tries to
 * break it: every tier is attacked with the full multiplier matrix from the
 * acceptance criteria (0, 1, 1.5, 2, 10, 1e6, negative, NaN, null) and the
 * suite fails if any accepted result crosses the tier ceiling or if any
 * malformed value is silently clamped instead of raising the coded error.</p>
 */
class EffectiveWeightFalsificationTest {

    private final EffectiveWeightCalculator calculator = new EffectiveWeightCalculator();

    /** The exact matrix named in the acceptance criteria. */
    static Stream<Double> acceptedMultipliers() {
        return Stream.of(0.0d, 1.0d, 1.5d, 2.0d, 10.0d, 1_000_000.0d);
    }

    static Stream<Double> rejectedMultipliers() {
        return Stream.of(-1.0d, -0.0001d, Double.NaN, Double.POSITIVE_INFINITY,
                Double.NEGATIVE_INFINITY);
    }

    @ParameterizedTest(name = "T1 ceiling holds for multiplier {0}")
    @MethodSource("acceptedMultipliers")
    @DisplayName("T1 never exceeds 1.5 under any accepted multiplier")
    void t1NeverExceedsCeiling(double multiplier) {
        double result = calculator.compute(Tier.T1, multiplier);
        assertTrue(result <= 1.5d,
                "T1 effective weight " + result + " exceeded hard ceiling 1.5 for multiplier " + multiplier);
        assertTrue(result >= 0.0d, "T1 effective weight must never be negative");
    }

    @ParameterizedTest(name = "T2 ceiling holds for multiplier {0}")
    @MethodSource("acceptedMultipliers")
    @DisplayName("T2 never exceeds 4.0 under any accepted multiplier")
    void t2NeverExceedsCeiling(double multiplier) {
        double result = calculator.compute(Tier.T2, multiplier);
        assertTrue(result <= 4.0d,
                "T2 effective weight " + result + " exceeded hard ceiling 4.0 for multiplier " + multiplier);
    }

    @ParameterizedTest(name = "T3 ceiling holds for multiplier {0}")
    @MethodSource("acceptedMultipliers")
    @DisplayName("T3 never exceeds 8.0 under any accepted multiplier")
    void t3NeverExceedsCeiling(double multiplier) {
        double result = calculator.compute(Tier.T3, multiplier);
        assertTrue(result <= 8.0d,
                "T3 effective weight " + result + " exceeded hard ceiling 8.0 for multiplier " + multiplier);
    }

    @ParameterizedTest(name = "rejected multiplier {0} raises coded error")
    @MethodSource("rejectedMultipliers")
    @DisplayName("negative, NaN and infinite multipliers raise WeightValidationException")
    void malformedMultipliersAreRejected(double multiplier) {
        for (Tier tier : Tier.values()) {
            WeightValidationException error = assertThrows(WeightValidationException.class,
                    () -> calculator.compute(tier, multiplier),
                    "tier " + tier + " accepted malformed multiplier " + multiplier);
            assertEquals("multiplier", error.field(),
                    "coded validation error must name the multiplier field");
        }
    }

    @Test
    @DisplayName("null multiplier raises coded error for every tier")
    void nullMultiplierIsRejected() {
        for (Tier tier : Tier.values()) {
            WeightValidationException error = assertThrows(WeightValidationException.class,
                    () -> calculator.compute(tier, null));
            assertEquals("multiplier", error.field());
        }
    }

    @Test
    @DisplayName("null tier raises coded error")
    void nullTierIsRejected() {
        WeightValidationException error = assertThrows(WeightValidationException.class,
                () -> calculator.compute(null, 1.0d));
        assertEquals("tier", error.field());
    }

    @Test
    @DisplayName("tier order T3 > T2 > T1 holds at the same multiplier")
    void tierOrderHoldsAtSameMultiplier() {
        double multiplier = 1.0d;
        double t1 = calculator.compute(Tier.T1, multiplier);
        double t2 = calculator.compute(Tier.T2, multiplier);
        double t3 = calculator.compute(Tier.T3, multiplier);
        assertTrue(t3 > t2, "T3 must outrank T2 at multiplier " + multiplier);
        assertTrue(t2 > t1, "T2 must outrank T1 at multiplier " + multiplier);
    }

    @Test
    @DisplayName("tier order survives extreme multipliers")
    void tierOrderHoldsAtExtremeMultiplier() {
        double multiplier = 1_000_000.0d;
        double t1 = calculator.compute(Tier.T1, multiplier);
        double t2 = calculator.compute(Tier.T2, multiplier);
        double t3 = calculator.compute(Tier.T3, multiplier);
        assertTrue(t3 > t2, "T3 ceiling must still outrank T2 ceiling");
        assertTrue(t2 > t1, "T2 ceiling must still outrank T1 ceiling");
    }

    @Test
    @DisplayName("same inputs produce bit-identical results")
    void computationIsDeterministic() {
        for (Tier tier : Tier.values()) {
            for (double multiplier : new double[] {0.0d, 1.0d, 1.5d, 2.0d, 10.0d, 1_000_000.0d}) {
                double first = calculator.compute(tier, multiplier);
                double second = calculator.compute(tier, multiplier);
                assertEquals(Double.doubleToLongBits(first), Double.doubleToLongBits(second),
                        "non-deterministic result for " + tier + " at " + multiplier);
            }
        }
    }

    @Test
    @DisplayName("tested matrix size is reported")
    void matrixSizeIsReported() {
        List<String> cases = new ArrayList<>();
        for (Tier tier : Tier.values()) {
            for (double multiplier : new double[] {0.0d, 1.0d, 1.5d, 2.0d, 10.0d, 1_000_000.0d}) {
                cases.add(tier + "@" + multiplier);
            }
        }
        // 3 tiers x 6 accepted multipliers = 18 accepted cases, plus 3 tiers x 5
        // rejected multipliers + 3 null-multiplier cases + 1 null-tier case.
        assertEquals(18, cases.size(), "accepted matrix size changed unexpectedly");
        assertTrue(cases.size() + 15 + 3 + 1 >= 37,
                "falsification matrix must cover at least 37 cases");
    }
}
