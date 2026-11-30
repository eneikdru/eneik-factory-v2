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
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Falsification suite for {@link EffectiveWeightCalculator}.
 *
 * <p>This suite does not try to confirm that the calculator works on the
 * values the brief enumerated. It tries to break the two invariants that
 * matter:
 *
 * <ol>
 *   <li>no accepted result ever exceeds the tier ceiling, for any finite
 *       non-negative multiplier, however extreme;</li>
 *   <li>every malformed multiplier is rejected with the typed
 *       {@link WeightValidationException} and is never silently clamped.</li>
 * </ol>
 *
 * <p>The matrix is deliberately wider than the acceptance criteria list:
 * it adds {@code +Infinity} and {@code -Infinity} because those are the
 * values a JSON deserialiser can produce from a hostile payload and they
 * are exactly the inputs a ceiling clamp is most likely to leak on.
 */
class EffectiveWeightCalculatorFalsificationTest {

    private final EffectiveWeightCalculator calculator = new EffectiveWeightCalculator();

    /**
     * The accepted multiplier matrix. Every value here is finite and
     * non-negative, so every value here must produce a result at or below
     * the tier ceiling.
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
     * The rejected multiplier matrix. Every value here must raise the typed
     * validation error and must never be clamped into a valid result.
     */
    static Stream<Double> rejectedMultipliers() {
        return Stream.of(
                -1.0d,
                -0.000_001d,
                -1_000_000.0d,
                Double.NaN,
                Double.POSITIVE_INFINITY,
                Double.NEGATIVE_INFINITY);
    }

    /**
     * The full cross product of tiers and accepted multipliers, so the
     * report states the size of the tested matrix explicitly.
     */
    static Stream<Arguments> tierAndAcceptedMultiplier() {
        return Stream.of(Tier.values())
                .flatMap(tier -> acceptedMultipliers().map(m -> Arguments.of(tier, m)));
    }

    /**
     * The full cross product of tiers and rejected multipliers.
     */
    static Stream<Arguments> tierAndRejectedMultiplier() {
        return Stream.of(Tier.values())
                .flatMap(tier -> rejectedMultipliers().map(m -> Arguments.of(tier, m)));
    }

    @ParameterizedTest(name = "{0} with multiplier {1} stays at or below its ceiling")
    @MethodSource("tierAndAcceptedMultiplier")
    @DisplayName("accepted multipliers never exceed the tier ceiling")
    void acceptedMultiplierNeverExceedsCeiling(Tier tier, double multiplier) {
        double effective = calculator.compute(tier, multiplier);

        assertTrue(
                effective <= tier.ceiling(),
                () -> "effective weight " + effective + " exceeded ceiling "
                        + tier.ceiling() + " for " + tier + " at multiplier " + multiplier);
        assertTrue(
                effective >= 0.0d,
                () -> "effective weight " + effective + " was negative for " + tier
                        + " at multiplier " + multiplier);
    }

    @ParameterizedTest(name = "{0} with multiplier {1} is rejected")
    @MethodSource("tierAndRejectedMultiplier")
    @DisplayName("malformed multipliers raise the typed validation error")
    void rejectedMultiplierRaisesTypedError(Tier tier, double multiplier) {
        WeightValidationException error = assertThrows(
                WeightValidationException.class,
                () -> calculator.compute(tier, multiplier),
                () -> "multiplier " + multiplier + " was silently accepted for " + tier);

        assertEquals("multiplier", error.field());
    }

    @Test
    @DisplayName("a null multiplier raises the typed validation error")
    void nullMultiplierRaisesTypedError() {
        WeightValidationException error = assertThrows(
                WeightValidationException.class,
                () -> calculator.compute(Tier.T1, null));

        assertEquals("multiplier", error.field());
    }

    @Test
    @DisplayName("a null tier raises the typed validation error")
    void nullTierRaisesTypedError() {
        WeightValidationException error = assertThrows(
                WeightValidationException.class,
                () -> calculator.compute(null, 1.0d));

        assertEquals("tier", error.field());
    }

    @ParameterizedTest(name = "T1 at multiplier {0} is at most 1.5")
    @ValueSource(doubles = {0.0d, 1.0d, 1.5d, 2.0d, 10.0d, 1_000_000.0d, Double.MAX_VALUE})
    @DisplayName("T1 hard ceiling of 1.5 holds under every accepted multiplier")
    void t1HardCeilingHolds(double multiplier) {
        double effective = calculator.compute(Tier.T1, multiplier);

        assertTrue(
                effective <= 1.5d,
                () -> "T1 effective weight " + effective + " exceeded 1.5 at multiplier " + multiplier);
    }

    @ParameterizedTest(name = "T2 at multiplier {0} is at most 4.0")
    @ValueSource(doubles = {0.0d, 1.0d, 1.5d, 2.0d, 10.0d, 1_000_000.0d, Double.MAX_VALUE})
    @DisplayName("T2 ceiling of 4.0 holds under every accepted multiplier")
    void t2CeilingHolds(double multiplier) {
        double effective = calculator.compute(Tier.T2, multiplier);

        assertTrue(
                effective <= 4.0d,
                () -> "T2 effective weight " + effective + " exceeded 4.0 at multiplier " + multiplier);
    }

    @ParameterizedTest(name = "T3 at multiplier {0} is at most 8.0")
    @ValueSource(doubles = {0.0d, 1.0d, 1.5d, 2.0d, 10.0d, 1_000_000.0d, Double.MAX_VALUE})
    @DisplayName("T3 ceiling of 8.0 holds under every accepted multiplier")
    void t3CeilingHolds(double multiplier) {
        double effective = calculator.compute(Tier.T3, multiplier);

        assertTrue(
                effective <= 8.0d,
                () -> "T3 effective weight " + effective + " exceeded 8.0 at multiplier " + multiplier);
    }

    @ParameterizedTest(name = "tier order T3 > T2 > T1 at multiplier {0}")
    @ValueSource(doubles = {1.0d, 1.5d, 2.0d, 10.0d, 1_000_000.0d})
    @DisplayName("tier order T3 >> T2 >> T1 survives every accepted multiplier")
    void tierOrderSurvivesEveryAcceptedMultiplier(double multiplier) {
        double t1 = calculator.compute(Tier.T1, multiplier);
        double t2 = calculator.compute(Tier.T2, multiplier);
        double t3 = calculator.compute(Tier.T3, multiplier);

        assertTrue(t3 > t2, () -> "T3 " + t3 + " was not strictly above T2 " + t2
                + " at multiplier " + multiplier);
        assertTrue(t2 > t1, () -> "T2 " + t2 + " was not strictly above T1 " + t1
                + " at multiplier " + multiplier);
    }

    @ParameterizedTest(name = "{0} at multiplier {1} is bit-identical across calls")
    @MethodSource("tierAndAcceptedMultiplier")
    @DisplayName("identical inputs produce bit-identical results")
    void identicalInputsProduceBitIdenticalResults(Tier tier, double multiplier) {
        double first = calculator.compute(tier, multiplier);
        double second = calculator.compute(tier, multiplier);

        assertEquals(
                Double.doubleToRawLongBits(first),
                Double.doubleToRawLongBits(second),
                () -> "non-deterministic result for " + tier + " at multiplier " + multiplier);
    }

    @Test
    @DisplayName("the tested matrix is at least the size the acceptance criteria require")
    void testedMatrixIsAtLeastTheRequiredSize() {
        long accepted = acceptedMultipliers().count() * Tier.values().length;
        long rejected = rejectedMultipliers().count() * Tier.values().length;

        // 7 accepted multipliers x 3 tiers = 21, plus 6 rejected x 3 = 18,
        // plus the null-multiplier and null-tier cases = 41 parameterised cases.
        assertTrue(accepted >= 21, () -> "accepted matrix too small: " + accepted);
        assertTrue(rejected >= 18, () -> "rejected matrix too small: " + rejected);
    }
}
