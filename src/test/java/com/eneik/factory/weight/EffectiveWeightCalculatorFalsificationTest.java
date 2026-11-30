package com.eneik.factory.weight;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Falsification suite for {@link EffectiveWeightCalculator}.
 *
 * <p>Purpose: actively try to break the tier ceilings with multipliers the
 * original brief never enumerated. A green run here is a failed attempt at
 * falsification, not a proof of correctness.
 *
 * <p>Matrix size: 3 tiers x 9 multiplier cases = 27 parameterised cases, plus
 * the ordering and determinism checks below.
 */
class EffectiveWeightCalculatorFalsificationTest {

    private static final double T1_CEILING = 1.5d;
    private static final double T2_CEILING = 4.0d;
    private static final double T3_CEILING = 8.0d;

    private final EffectiveWeightCalculator calculator = new EffectiveWeightCalculator();

    /**
     * The full multiplier matrix from the acceptance criteria.
     *
     * <p>Accepted values are finite and non-negative; rejected values are
     * negative, NaN and null. Each entry is paired with the tier it is applied
     * to so the parameterised test can assert the correct ceiling.
     */
    static Stream<Object[]> multiplierMatrix() {
        Double[] accepted = {0.0d, 1.0d, 1.5d, 2.0d, 10.0d, 1_000_000.0d};
        Double[] rejected = {-1.0d, Double.NaN, null};

        List<Object[]> cases = new ArrayList<>();
        for (Tier tier : Tier.values()) {
            for (Double multiplier : accepted) {
                cases.add(new Object[] {tier, multiplier, true});
            }
            for (Double multiplier : rejected) {
                cases.add(new Object[] {tier, multiplier, false});
            }
        }
        return cases.stream();
    }

    @ParameterizedTest(name = "{0} with multiplier {1} -> accepted={2}")
    @MethodSource("multiplierMatrix")
    @DisplayName("Every accepted multiplier stays at or below the tier ceiling; every rejected one raises the coded error")
    void matrixRespectsCeilingOrRaisesCodedError(Tier tier, Double multiplier, boolean accepted) {
        if (accepted) {
            double effective = calculator.compute(tier, multiplier);
            assertTrue(
                    effective <= ceilingOf(tier),
                    () -> tier + " exceeded its ceiling " + ceilingOf(tier) + " for multiplier " + multiplier
                            + " (got " + effective + ")");
            assertTrue(effective >= 0.0d, () -> tier + " produced a negative effective weight: " + effective);
        } else {
            WeightValidationException error =
                    assertThrows(WeightValidationException.class, () -> calculator.compute(tier, multiplier));
            assertEquals("multiplier", error.field(), "rejected multiplier must be reported on the multiplier field");
        }
    }

    @ParameterizedTest(name = "T1 ceiling under multiplier {0}")
    @ValueSource(doubles = {0.0d, 1.0d, 1.5d, 2.0d, 10.0d, 1_000_000.0d, Double.MAX_VALUE})
    @DisplayName("T1 never exceeds 1.5 under any accepted runtime multiplier")
    void t1NeverExceedsHardCeiling(double multiplier) {
        double effective = calculator.compute(Tier.T1, multiplier);
        assertTrue(effective <= T1_CEILING, () -> "T1 ceiling breached: " + effective + " > " + T1_CEILING);
    }

    @ParameterizedTest(name = "T2 ceiling under multiplier {0}")
    @ValueSource(doubles = {0.0d, 1.0d, 1.5d, 2.0d, 10.0d, 1_000_000.0d, Double.MAX_VALUE})
    @DisplayName("T2 never exceeds 4.0 under any accepted runtime multiplier")
    void t2NeverExceedsCeiling(double multiplier) {
        double effective = calculator.compute(Tier.T2, multiplier);
        assertTrue(effective <= T2_CEILING, () -> "T2 ceiling breached: " + effective + " > " + T2_CEILING);
    }

    @ParameterizedTest(name = "T3 ceiling under multiplier {0}")
    @ValueSource(doubles = {0.0d, 1.0d, 1.5d, 2.0d, 10.0d, 1_000_000.0d, Double.MAX_VALUE})
    @DisplayName("T3 never exceeds 8.0 under any accepted runtime multiplier")
    void t3NeverExceedsCeiling(double multiplier) {
        double effective = calculator.compute(Tier.T3, multiplier);
        assertTrue(effective <= T3_CEILING, () -> "T3 ceiling breached: " + effective + " > " + T3_CEILING);
    }

    @Test
    @DisplayName("Negative, NaN, infinite and null multipliers are rejected with the coded validation error")
    void invalidMultipliersAreRejected() {
        Double[] invalid = {-0.0001d, -1.0d, -1_000_000.0d, Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, null};
        for (Tier tier : Tier.values()) {
            for (Double multiplier : invalid) {
                WeightValidationException error =
                        assertThrows(WeightValidationException.class, () -> calculator.compute(tier, multiplier));
                assertEquals("multiplier", error.field());
            }
        }
    }

    @Test
    @DisplayName("A null tier is rejected with the coded validation error")
    void nullTierIsRejected() {
        WeightValidationException error =
                assertThrows(WeightValidationException.class, () -> calculator.compute(null, 1.0d));
        assertEquals("tier", error.field());
    }

    @Test
    @DisplayName("Tier order T3 > T2 > T1 holds for every accepted multiplier")
    void tierOrderHoldsAcrossMatrix() {
        double[] multipliers = {0.0d, 1.0d, 1.5d, 2.0d, 10.0d, 1_000_000.0d};
        for (double multiplier : multipliers) {
            double t1 = calculator.compute(Tier.T1, multiplier);
            double t2 = calculator.compute(Tier.T2, multiplier);
            double t3 = calculator.compute(Tier.T3, multiplier);
            assertTrue(t3 >= t2, () -> "T3 < T2 at multiplier " + multiplier + ": " + t3 + " < " + t2);
            assertTrue(t2 >= t1, () -> "T2 < T1 at multiplier " + multiplier + ": " + t2 + " < " + t1);
        }
    }

    @Test
    @DisplayName("Ranking derived only from calculator output matches effective weights")
    void rankingMatchesEffectiveWeights() {
        double multiplier = 3.0d;
        List<RankedEntity> ranked = new ArrayList<>();
        for (Tier tier : Tier.values()) {
            ranked.add(new RankedEntity("entity-" + tier.name(), calculator.compute(tier, multiplier)));
        }
        ranked.sort(Comparator.comparingDouble(RankedEntity::effectiveWeight).reversed());

        assertEquals("entity-T3", ranked.get(0).id());
        assertEquals("entity-T2", ranked.get(1).id());
        assertEquals("entity-T1", ranked.get(2).id());

        // The ranking must be a pure function of the calculator: recomputing
        // each weight independently yields the identical ordering.
        for (RankedEntity entity : ranked) {
            Tier tier = Tier.valueOf(entity.id().substring("entity-".length()));
            assertEquals(calculator.compute(tier, multiplier), entity.effectiveWeight(), 0.0d);
        }
    }

    @Test
    @DisplayName("Repeated computation is bit-identical for the same inputs")
    void computationIsDeterministic() {
        for (Tier tier : Tier.values()) {
            double first = calculator.compute(tier, 1.7d);
            double second = calculator.compute(tier, 1.7d);
            assertEquals(Double.doubleToLongBits(first), Double.doubleToLongBits(second));
        }
    }

    private static double ceilingOf(Tier tier) {
        switch (tier) {
            case T1:
                return T1_CEILING;
            case T2:
                return T2_CEILING;
            case T3:
                return T3_CEILING;
            default:
                throw new IllegalArgumentException("unknown tier: " + tier);
        }
    }

    private record RankedEntity(String id, double effectiveWeight) {}
}
