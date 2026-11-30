package com.eneik.factory.weight;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Falsification suite for the canonical effective-weight calculator.
 *
 * <p>This suite does not try to confirm that the calculator works; it tries to
 * break the tier ceilings with extreme and malformed multipliers that the
 * original brief never enumerated. A green run here is a failed attempt at
 * falsification, not a proof of correctness.</p>
 *
 * <p>The tested matrix is deterministic: every multiplier is a literal, so the
 * same commit always produces the same result. No random source, clock or
 * generated id feeds any assertion.</p>
 */
class EffectiveWeightFalsificationTest {

    /** Absolute tolerance for floating-point comparisons across the matrix. */
    private static final double EPSILON = 1e-9d;

    private final EffectiveWeightCalculator calculator = new EffectiveWeightCalculator();

    /**
     * The accepted multiplier matrix: every value here must resolve to a finite
     * weight that never exceeds the tier ceiling.
     */
    static Stream<Double> acceptedMultipliers() {
        return Stream.of(
                0.0d,
                1.0d,
                1.5d,
                2.0d,
                10.0d,
                1_000_000.0d,
                Double.MAX_VALUE);
    }

    /**
     * The rejected multiplier matrix: every value here must raise the coded
     * validation error rather than being silently clamped.
     */
    static Stream<Double> rejectedMultipliers() {
        return Stream.of(
                -1.0d,
                -0.0001d,
                Double.NEGATIVE_INFINITY,
                Double.POSITIVE_INFINITY,
                Double.NaN);
    }

    static Stream<Arguments> acceptedMatrix() {
        return Stream.of(Tier.values())
                .flatMap(tier -> acceptedMultipliers().map(m -> Arguments.of(tier, m)));
    }

    static Stream<Arguments> rejectedMatrix() {
        return Stream.of(Tier.values())
                .flatMap(tier -> rejectedMultipliers().map(m -> Arguments.of(tier, m)));
    }

    @ParameterizedTest(name = "{0} with multiplier {1} stays at or below its ceiling")
    @MethodSource("acceptedMatrix")
    @DisplayName("accepted multipliers never breach the tier ceiling")
    void acceptedMultipliersNeverBreachCeiling(Tier tier, double multiplier) {
        double effective = calculator.compute(tier, multiplier);

        assertTrue(Double.isFinite(effective),
                () -> "effective weight must be finite for " + tier + " x " + multiplier);
        assertTrue(effective <= tier.ceiling() + EPSILON,
                () -> "effective weight " + effective + " breached ceiling " + tier.ceiling()
                        + " for " + tier + " x " + multiplier);
        assertTrue(effective >= 0.0d,
                () -> "effective weight must be non-negative for " + tier + " x " + multiplier);
    }

    @ParameterizedTest(name = "{0} with multiplier {1} raises a coded validation error")
    @MethodSource("rejectedMatrix")
    @DisplayName("rejected multipliers raise the coded validation error")
    void rejectedMultipliersRaiseCodedError(Tier tier, double multiplier) {
        WeightValidationException error = assertThrows(WeightValidationException.class,
                () -> calculator.compute(tier, multiplier));

        assertEquals("multiplier", error.field(),
                () -> "validation error must be coded on the multiplier field for " + multiplier);
    }

    @Test
    @DisplayName("T1 never exceeds 1.5 under any accepted multiplier")
    void t1NeverExceedsHardCeiling() {
        acceptedMultipliers().forEach(multiplier -> {
            double effective = calculator.compute(Tier.T1, multiplier);
            assertTrue(effective <= 1.5d + EPSILON,
                    () -> "T1 breached 1.5 for multiplier " + multiplier + ": " + effective);
        });
    }

    @Test
    @DisplayName("T2 never exceeds 4.0 under any accepted multiplier")
    void t2NeverExceedsCeiling() {
        acceptedMultipliers().forEach(multiplier -> {
            double effective = calculator.compute(Tier.T2, multiplier);
            assertTrue(effective <= 4.0d + EPSILON,
                    () -> "T2 breached 4.0 for multiplier " + multiplier + ": " + effective);
        });
    }

    @Test
    @DisplayName("T3 never exceeds 8.0 under any accepted multiplier")
    void t3NeverExceedsCeiling() {
        acceptedMultipliers().forEach(multiplier -> {
            double effective = calculator.compute(Tier.T3, multiplier);
            assertTrue(effective <= 8.0d + EPSILON,
                    () -> "T3 breached 8.0 for multiplier " + multiplier + ": " + effective);
        });
    }

    @Test
    @DisplayName("a null multiplier raises a coded validation error")
    void nullMultiplierRaisesCodedError() {
        WeightValidationException error = assertThrows(WeightValidationException.class,
                () -> calculator.compute(Tier.T1, null));
        assertEquals("multiplier", error.field());
    }

    @Test
    @DisplayName("a null tier raises a coded validation error")
    void nullTierRaisesCodedError() {
        WeightValidationException error = assertThrows(WeightValidationException.class,
                () -> calculator.compute(null, 1.0d));
        assertEquals("tier", error.field());
    }

    @Test
    @DisplayName("tier order T3 > T2 > T1 holds at the ceiling")
    void tierOrderHoldsAtCeiling() {
        double t1 = calculator.compute(Tier.T1, 1_000_000.0d);
        double t2 = calculator.compute(Tier.T2, 1_000_000.0d);
        double t3 = calculator.compute(Tier.T3, 1_000_000.0d);

        assertTrue(t3 > t2, () -> "T3 ceiling must outrank T2: " + t3 + " vs " + t2);
        assertTrue(t2 > t1, () -> "T2 ceiling must outrank T1: " + t2 + " vs " + t1);
    }

    @Test
    @DisplayName("the same inputs always produce a bit-identical result")
    void computationIsDeterministic() {
        double first = calculator.compute(Tier.T2, 1.5d);
        double second = calculator.compute(Tier.T2, 1.5d);
        assertEquals(Double.doubleToLongBits(first), Double.doubleToLongBits(second));
    }
}
