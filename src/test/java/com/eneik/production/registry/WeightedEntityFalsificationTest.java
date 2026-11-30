package com.eneik.production.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Falsification suite for the production {@link WeightedEntity} resolver.
 *
 * <p>Attacks the resolver with the same adversarial multiplier matrix as the
 * factory calculator suite, proving the T1 hard ceiling of 1.5 and the
 * T3 >> T2 >> T1 ordering hold for inputs the brief never enumerated.
 *
 * <p>All comparisons use {@link BigDecimal#compareTo} so no floating-point
 * or JSON-boundary type confusion can mask a real ceiling breach.
 */
class WeightedEntityFalsificationTest {

    static Stream<BigDecimal> acceptedMultipliers() {
        return Stream.of(
                new BigDecimal("0"),
                new BigDecimal("1"),
                new BigDecimal("1.5"),
                new BigDecimal("2"),
                new BigDecimal("10"),
                new BigDecimal("1000000"));
    }

    private static WeightedEntity entity(String code, WeightTier tier) {
        return WeightedEntity.ingest(code, tier.code());
    }

    // ------------------------------------------------------------------
    // T1 hard ceiling: never above 1.5 under any accepted multiplier.
    // ------------------------------------------------------------------

    @ParameterizedTest(name = "T1 with multiplier {0} stays at or below 1.5")
    @MethodSource("acceptedMultipliers")
    @DisplayName("T1 hard ceiling is never exceeded")
    void t1NeverExceedsHardCeiling(BigDecimal multiplier) {
        WeightedEntity t1 = entity("E-T1", WeightTier.T1);
        BigDecimal result = t1.effectiveWeight(multiplier);
        assertTrue(result.compareTo(new BigDecimal("1.5")) <= 0,
                "T1 effective weight must never exceed 1.5 but was " + result
                        + " for multiplier " + multiplier);
        assertTrue(result.compareTo(BigDecimal.ZERO) >= 0,
                "T1 effective weight must never be negative but was " + result);
    }

    @Test
    @DisplayName("T1 at multiplier 1.5 equals its ceiling exactly")
    void t1AtBoundaryMultiplierEqualsCeiling() {
        WeightedEntity t1 = entity("E-T1", WeightTier.T1);
        assertEquals(0, t1.effectiveWeight(new BigDecimal("1.5"))
                .compareTo(new BigDecimal("1.5")));
    }

    @Test
    @DisplayName("T1 at multiplier 2.0 is clamped to 1.5")
    void t1AtDoubleMultiplierIsClamped() {
        WeightedEntity t1 = entity("E-T1", WeightTier.T1);
        assertEquals(0, t1.effectiveWeight(new BigDecimal("2"))
                .compareTo(new BigDecimal("1.5")));
    }

    @Test
    @DisplayName("T1 at multiplier 1e6 is clamped to 1.5")
    void t1AtHugeMultiplierIsClamped() {
        WeightedEntity t1 = entity("E-T1", WeightTier.T1);
        assertEquals(0, t1.effectiveWeight(new BigDecimal("1000000"))
                .compareTo(new BigDecimal("1.5")));
    }

    // ------------------------------------------------------------------
    // T2 and T3 ceilings.
    // ------------------------------------------------------------------

    @ParameterizedTest(name = "T2 with multiplier {0} stays at or below 4.0")
    @MethodSource("acceptedMultipliers")
    @DisplayName("T2 ceiling is never exceeded")
    void t2NeverExceedsCeiling(BigDecimal multiplier) {
        WeightedEntity t2 = entity("E-T2", WeightTier.T2);
        BigDecimal result = t2.effectiveWeight(multiplier);
        assertTrue(result.compareTo(new BigDecimal("4.0")) <= 0,
                "T2 effective weight must never exceed 4.0 but was " + result);
    }

    @ParameterizedTest(name = "T3 with multiplier {0} stays at or below 8.0")
    @MethodSource("acceptedMultipliers")
    @DisplayName("T3 ceiling is never exceeded")
    void t3NeverExceedsCeiling(BigDecimal multiplier) {
        WeightedEntity t3 = entity("E-T3", WeightTier.T3);
        BigDecimal result = t3.effectiveWeight(multiplier);
        assertTrue(result.compareTo(new BigDecimal("8.0")) <= 0,
                "T3 effective weight must never exceed 8.0 but was " + result);
    }

    // ------------------------------------------------------------------
    // Rejected inputs.
    // ------------------------------------------------------------------

    @Test
    @DisplayName("Null multiplier is rejected")
    void nullMultiplierIsRejected() {
        WeightedEntity t1 = entity("E-T1", WeightTier.T1);
        assertThrows(NullPointerException.class, () -> t1.effectiveWeight(null));
    }

    @Test
    @DisplayName("Unknown tier code is rejected with a deterministic error naming the entity")
    void unknownTierIsRejected() {
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> WeightedEntity.ingest("E-BAD", "T9"));
        assertTrue(ex.getMessage().contains("E-BAD"),
                "error must name the offending entity code");
    }

    // ------------------------------------------------------------------
    // Tier ordering and single source of truth.
    // ------------------------------------------------------------------

    @Test
    @DisplayName("Tier ceilings preserve T3 >> T2 >> T1 ordering")
    void tierCeilingsPreserveOrdering() {
        assertTrue(WeightTier.T3.maxWeight().compareTo(WeightTier.T2.maxWeight()) > 0);
        assertTrue(WeightTier.T2.maxWeight().compareTo(WeightTier.T1.maxWeight()) > 0);
    }

    @Test
    @DisplayName("Tier ordering holds under the same accepted multiplier")
    void tierOrderingHoldsUnderSameMultiplier() {
        WeightedEntity t1 = entity("E-T1", WeightTier.T1);
        WeightedEntity t2 = entity("E-T2", WeightTier.T2);
        WeightedEntity t3 = entity("E-T3", WeightTier.T3);
        for (BigDecimal multiplier : new BigDecimal[] {
                new BigDecimal("0"), new BigDecimal("1"), new BigDecimal("1.5"),
                new BigDecimal("2"), new BigDecimal("10"), new BigDecimal("1000000")}) {
            BigDecimal w1 = t1.effectiveWeight(multiplier);
            BigDecimal w2 = t2.effectiveWeight(multiplier);
            BigDecimal w3 = t3.effectiveWeight(multiplier);
            assertTrue(w3.compareTo(w2) >= 0,
                    "T3 must not fall below T2 at multiplier " + multiplier);
            assertTrue(w2.compareTo(w1) >= 0,
                    "T2 must not fall below T1 at multiplier " + multiplier);
        }
    }

    @Test
    @DisplayName("Entity weights are read from the tier table, not re-declared")
    void entityWeightsComeFromTierTable() {
        WeightedEntity t1 = entity("E-T1", WeightTier.T1);
        assertEquals(0, t1.baseWeight().compareTo(WeightTier.T1.baseWeight()));
        assertEquals(0, t1.maxWeight().compareTo(WeightTier.T1.maxWeight()));
    }
}
