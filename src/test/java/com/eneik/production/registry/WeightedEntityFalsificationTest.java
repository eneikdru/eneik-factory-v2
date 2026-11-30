package com.eneik.production.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Falsification suite for {@link WeightedEntity#effectiveWeight(BigDecimal)}.
 *
 * <p>Attacks the resolver with the same extreme multiplier matrix used for the
 * double-based calculator, proving the BigDecimal path also clamps at the tier
 * maximum and that a mixed-tier ranking is ordered by effective weight.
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

    @ParameterizedTest(name = "T1 effective weight clamped for multiplier={0}")
    @MethodSource("acceptedMultipliers")
    @DisplayName("T1 effective weight never exceeds 1.5")
    void t1Clamped(BigDecimal multiplier) {
        WeightedEntity entity = WeightedEntity.ingest("ENT-001", "T1");
        BigDecimal effective = entity.effectiveWeight(multiplier);
        assertTrue(effective.compareTo(new BigDecimal("1.5")) <= 0,
                "T1 effective weight " + effective + " exceeded 1.5 for multiplier " + multiplier);
    }

    @ParameterizedTest(name = "T2 effective weight clamped for multiplier={0}")
    @MethodSource("acceptedMultipliers")
    @DisplayName("T2 effective weight never exceeds 4.0")
    void t2Clamped(BigDecimal multiplier) {
        WeightedEntity entity = WeightedEntity.ingest("ENT-031", "T2");
        BigDecimal effective = entity.effectiveWeight(multiplier);
        assertTrue(effective.compareTo(new BigDecimal("4.0")) <= 0,
                "T2 effective weight " + effective + " exceeded 4.0 for multiplier " + multiplier);
    }

    @ParameterizedTest(name = "T3 effective weight clamped for multiplier={0}")
    @MethodSource("acceptedMultipliers")
    @DisplayName("T3 effective weight never exceeds 8.0")
    void t3Clamped(BigDecimal multiplier) {
        WeightedEntity entity = WeightedEntity.ingest("ENT-061", "T3");
        BigDecimal effective = entity.effectiveWeight(multiplier);
        assertTrue(effective.compareTo(new BigDecimal("8.0")) <= 0,
                "T3 effective weight " + effective + " exceeded 8.0 for multiplier " + multiplier);
    }

    @Test
    @DisplayName("null multiplier is rejected, not silently clamped")
    void nullMultiplierRejected() {
        WeightedEntity entity = WeightedEntity.ingest("ENT-001", "T1");
        assertThrows(NullPointerException.class, () -> entity.effectiveWeight(null));
    }

    @Test
    @DisplayName("unknown tier is rejected with a deterministic error")
    void unknownTierRejected() {
        IllegalArgumentException failure = assertThrows(IllegalArgumentException.class,
                () -> WeightedEntity.ingest("ENT-999", "T9"));
        assertTrue(failure.getMessage().contains("ENT-999"),
                "error must name the offending entity code");
    }

    @Test
    @DisplayName("mixed-tier ranking is ordered by effective weight, not by declaration order")
    void mixedTierRankingOrderedByEffectiveWeight() {
        List<WeightedEntity> entities = new ArrayList<>();
        entities.add(WeightedEntity.ingest("ENT-001", "T1"));
        entities.add(WeightedEntity.ingest("ENT-061", "T3"));
        entities.add(WeightedEntity.ingest("ENT-031", "T2"));

        BigDecimal multiplier = new BigDecimal("1");
        entities.sort(Comparator.comparing((WeightedEntity e) -> e.effectiveWeight(multiplier)).reversed());

        assertEquals("ENT-061", entities.get(0).code(), "T3 entity must rank first");
        assertEquals("ENT-031", entities.get(1).code(), "T2 entity must rank second");
        assertEquals("ENT-001", entities.get(2).code(), "T1 entity must rank last");
    }

    @Test
    @DisplayName("ranking order is stable at the extreme multiplier 1e6")
    void mixedTierRankingStableAtExtremeMultiplier() {
        List<WeightedEntity> entities = new ArrayList<>();
        entities.add(WeightedEntity.ingest("ENT-001", "T1"));
        entities.add(WeightedEntity.ingest("ENT-061", "T3"));
        entities.add(WeightedEntity.ingest("ENT-031", "T2"));

        BigDecimal multiplier = new BigDecimal("1000000");
        entities.sort(Comparator.comparing((WeightedEntity e) -> e.effectiveWeight(multiplier)).reversed());

        assertEquals("ENT-061", entities.get(0).code());
        assertEquals("ENT-031", entities.get(1).code());
        assertEquals("ENT-001", entities.get(2).code());
    }
}
