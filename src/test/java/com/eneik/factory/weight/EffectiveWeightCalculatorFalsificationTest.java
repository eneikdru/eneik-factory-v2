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
 *   <li>tier order T3 &gt; T2 &gt; T1 holds for every accepted multiplier.</li>
 * </ol>
 *
 * <p>The multiplier matrix deliberately includes values the brief never
 * enumerated: 0, 1, 1.5, 2, 10, 1e6, negative, NaN, null, and infinities.
 *
 * <p>All assertions use exact {@code double} comparison on values that are
 * exactly representable in binary floating point (1.0, 1.5, 2.5, 4.0, 5.0,
 * 8.0 and their products by the listed multipliers), so there is no tolerance
 * question and no JSON serialization boundary involved.
 */
class EffectiveWeightCalculatorFalsificationTest {

    private final EffectiveWeightCalculator calculator = new EffectiveWeightCalculator();

    /** The accepted (finite, non-negative) part of the falsification matrix. */
    static Stream<Double> acceptedMultipliers() {
        return Stream.of(0.0d, 1.0d, 1.5d, 2.0d, 10.0d, 1_000_000.0d, Double.MAX_VALUE);
    }

    /** The rejected part of the falsification matrix. */
    static Stream<Double> rejectedMultipliers() {
        return Stream.of(-1.0d, -0.0001d, -1_000_000.0d, Double.NaN,
                Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY);
    }

    // ------------------------------------------------------------------
    // T1 hard ceiling: base 1.0, ceiling 1.5
    // ------------------------------------------------------------------

    @ParameterizedTest(name = "T1 with multiplier {0} never exceeds 1.5")
    @MethodSource("acceptedMultipliers")
    @DisplayName("T1 hard ceiling holds for every accepted multiplier")
    void t1NeverExceedsHardCeiling(double multiplier) {
        double result = calculator.compute(Tier.T1, multiplier);

        assertTrue(result <= 1.5d,
                "T1 exceeded its hard ceiling 1.5 for multiplier " + multiplier + ": " + result);
        assertEquals(Math.min(1.0d * multiplier, 1.5d), result, 0.0d,
                "T1 result must equal min(base * multiplier, ceiling) for multiplier " + multiplier);
    }

    @Test
    @DisplayName("T1 saturates exactly at 1.5 for a huge multiplier")
    void t1SaturatesAtCeiling() {
        assertEquals(1.5d, calculator.compute(Tier.T1, 1_000_000.0d), 0.0d);
        assertEquals(1.5d, calculator.compute(Tier.T1, Double.MAX_VALUE), 0.0d);
    }

    @Test
    @DisplayName("T1 with multiplier 1.5 is exactly the ceiling, not above it")
    void t1AtBoundaryMultiplierIsExactlyCeiling() {
        assertEquals(1.5d, calculator.compute(Tier.T1, 1.5d), 0.0d);
    }

    // ------------------------------------------------------------------
    // T2 ceiling: base 2.5, ceiling 4.0
    // ------------------------------------------------------------------

    @ParameterizedTest(name = "T2 with multiplier {0} never exceeds 4.0")
    @MethodSource("acceptedMultipliers")
    @DisplayName("T2 ceiling holds for every accepted multiplier")
    void t2NeverExceedsCeiling(double multiplier) {
        double result = calculator.compute(Tier.T2, multiplier);

        assertTrue(result <= 4.0d,
                "T2 exceeded its ceiling 4.0 for multiplier " + multiplier + ": " + result);
        assertEquals(Math.min(2.5d * multiplier, 4.0d), result, 0.0d,
                "T2 result must equal min(base * multiplier, ceiling) for multiplier " + multiplier);
    }

    // ------------------------------------------------------------------
    // T3 ceiling: base 5.0, ceiling 8.0
    // ------------------------------------------------------------------

    @ParameterizedTest(name = "T3 with multiplier {0} never exceeds 8.0")
    @MethodSource("acceptedMultipliers")
    @DisplayName("T3 ceiling holds for every accepted multiplier")
    void t3NeverExceedsCeiling(double multiplier) {
        double result = calculator.compute(Tier.T3, multiplier);

        assertTrue(result <= 8.0d,
                "T3 exceeded its ceiling 8.0 for multiplier " + multiplier + ": " + result);
        assertEquals(Math.min(5.0d * multiplier, 8.0d), result, 0.0d,
                "T3 result must equal min(base * multiplier, ceiling) for multiplier " + multiplier);
    }

    // ------------------------------------------------------------------
    // Rejected inputs: every one must raise the coded validation error
    // ------------------------------------------------------------------

    @ParameterizedTest(name = "multiplier {0} is rejected with a coded error")
    @MethodSource("rejectedMultipliers")
    @DisplayName("negative, NaN and infinite multipliers raise WeightValidationException")
    void rejectedMultipliersRaiseCodedError(double multiplier) {
        for (Tier tier : Tier.values()) {
            WeightValidationException error = assertThrows(WeightValidationException.class,
                    () -> calculator.compute(tier, multiplier),
                    "tier " + tier + " must reject multiplier " + multiplier);
            assertEquals("multiplier", error.field(),
                    "the coded error must name the multiplier field for tier " + tier);
        }
    }

    @Test
    @DisplayName("a null multiplier raises a coded error naming the multiplier field")
    void nullMultiplierRaisesCodedError() {
        for (Tier tier : Tier.values()) {
            WeightValidationException error = assertThrows(WeightValidationException.class,
                    () -> calculator.compute(tier, null),
                    "tier " + tier + " must reject a null multiplier");
            assertEquals("multiplier", error.field());
        }
    }

    @Test
    @DisplayName("a null tier raises a coded error naming the tier field")
    void nullTierRaisesCodedError() {
        WeightValidationException error = assertThrows(WeightValidationException.class,
                () -> calculator.compute(null, 1.0d));
        assertEquals("tier", error.field());
    }

    // ------------------------------------------------------------------
    // Tier order: T3 > T2 > T1 for every accepted multiplier
    // ------------------------------------------------------------------

    @ParameterizedTest(name = "tier order T3 > T2 > T1 holds at multiplier {0}")
    @ValueSource(doubles = {0.0d, 1.0d, 1.5d, 2.0d, 10.0d, 1_000_000.0d})
    @DisplayName("tier order is preserved for every accepted multiplier")
    void tierOrderIsPreserved(double multiplier) {
        double t1 = calculator.compute(Tier.T1, multiplier);
        double t2 = calculator.compute(Tier.T2, multiplier);
        double t3 = calculator.compute(Tier.T3, multiplier);

        assertTrue(t3 > t2,
                "T3 must outrank T2 at multiplier " + multiplier + " but got T3=" + t3 + " T2=" + t2);
        assertTrue(t2 > t1,
                "T2 must outrank T1 at multiplier " + multiplier + " but got T2=" + t2 + " T1=" + t1);
    }

    // ------------------------------------------------------------------
    // Determinism: same inputs, bit-identical result
    // ------------------------------------------------------------------

    @Test
    @DisplayName("repeated resolution of the same inputs is bit-identical")
    void resolutionIsDeterministic() {
        for (Tier tier : Tier.values()) {
            for (double multiplier : new double[] {0.0d, 1.0d, 1.5d, 2.0d, 10.0d, 1_000_000.0d}) {
                double first = calculator.compute(tier, multiplier);
                double second = calculator.compute(tier, multiplier);
                assertEquals(Double.doubleToLongBits(first), Double.doubleToLongBits(second),
                        "resolution of " + tier + " at " + multiplier + " must be bit-identical");
            }
        }
    }

    // ------------------------------------------------------------------
    // Tier table sanity: the ceilings the suite relies on are the real ones
    // ------------------------------------------------------------------

    @Test
    @DisplayName("tier base weights and ceilings match the brief")
    void tierTableMatchesBrief() {
        assertEquals(1.0d, Tier.T1.baseWeight(), 0.0d);
        assertEquals(1.5d, Tier.T1.ceiling(), 0.0d);
        assertEquals(2.5d, Tier.T2.baseWeight(), 0.0d);
        assertEquals(4.0d, Tier.T2.ceiling(), 0.0d);
        assertEquals(5.0d, Tier.T3.baseWeight(), 0.0d);
        assertEquals(8.0d, Tier.T3.ceiling(), 0.0d);
    }
}
