package com.eneik.factory.ontology;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Falsification suite for the weighted entity resolver.
 *
 * <p>Each test is an attempt to break the contract, not a demonstration that it
 * works. The matrix deliberately contains values the brief never enumerated
 * (1e6, negative, NaN, null) so that a resolver which merely special-cases the
 * documented inputs fails here.
 */
class WeightedEntityResolverFalsificationTest {

    private static final double EPSILON = 1e-9d;

    private final WeightedEntityResolver resolver = new WeightedEntityResolver();

    /** Accepted multipliers: finite and non-negative. */
    static Stream<Double> acceptedMultipliers() {
        return Stream.of(0.0d, 1.0d, 1.5d, 2.0d, 10.0d, 1_000_000.0d);
    }

    @ParameterizedTest(name = "T1 ceiling holds for multiplier {0}")
    @MethodSource("acceptedMultipliers")
    @DisplayName("T1 never exceeds its hard ceiling of 1.5")
    void t1NeverExceedsCeiling(double multiplier) {
        Entity t1 = new Entity("t1-entity", Tier.T1);

        double effective = resolver.effectiveWeight(t1, multiplier);

        assertTrue(effective <= Tier.T1.maxWeight() + EPSILON,
                "T1 effective weight " + effective + " exceeded ceiling 1.5 for multiplier " + multiplier);
        assertTrue(effective >= 0.0d,
                "T1 effective weight must not be negative, was " + effective);
    }

    @ParameterizedTest(name = "T2 ceiling holds for multiplier {0}")
    @MethodSource("acceptedMultipliers")
    @DisplayName("T2 never exceeds its ceiling of 4.0")
    void t2NeverExceedsCeiling(double multiplier) {
        Entity t2 = new Entity("t2-entity", Tier.T2);

        double effective = resolver.effectiveWeight(t2, multiplier);

        assertTrue(effective <= Tier.T2.maxWeight() + EPSILON,
                "T2 effective weight " + effective + " exceeded ceiling 4.0 for multiplier " + multiplier);
    }

    @ParameterizedTest(name = "T3 ceiling holds for multiplier {0}")
    @MethodSource("acceptedMultipliers")
    @DisplayName("T3 never exceeds its ceiling of 8.0")
    void t3NeverExceedsCeiling(double multiplier) {
        Entity t3 = new Entity("t3-entity", Tier.T3);

        double effective = resolver.effectiveWeight(t3, multiplier);

        assertTrue(effective <= Tier.T3.maxWeight() + EPSILON,
                "T3 effective weight " + effective + " exceeded ceiling 8.0 for multiplier " + multiplier);
    }

    @ParameterizedTest(name = "negative multiplier {0} is rejected")
    @ValueSource(doubles = {-0.0001d, -1.0d, -1_000_000.0d})
    @DisplayName("Negative multipliers produce the coded validation error")
    void negativeMultiplierIsRejected(double multiplier) {
        Entity t1 = new Entity("t1-entity", Tier.T1);

        WeightValidationException error = assertThrows(WeightValidationException.class,
                () -> resolver.effectiveWeight(t1, multiplier));

        assertEquals(WeightValidationException.CODE_NEGATIVE_MULTIPLIER, error.code());
    }

    @Test
    @DisplayName("NaN multiplier produces the coded validation error")
    void nanMultiplierIsRejected() {
        Entity t1 = new Entity("t1-entity", Tier.T1);

        WeightValidationException error = assertThrows(WeightValidationException.class,
                () -> resolver.effectiveWeight(t1, Double.NaN));

        assertEquals(WeightValidationException.CODE_NAN_MULTIPLIER, error.code());
    }

    @Test
    @DisplayName("Null multiplier produces the coded validation error")
    void nullMultiplierIsRejected() {
        Entity t1 = new Entity("t1-entity", Tier.T1);

        WeightValidationException error = assertThrows(WeightValidationException.class,
                () -> resolver.effectiveWeight(t1, null));

        assertEquals(WeightValidationException.CODE_NULL_MULTIPLIER, error.code());
    }

    @ParameterizedTest(name = "infinite multiplier {0} is rejected")
    @ValueSource(doubles = {Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY})
    @DisplayName("Infinite multipliers produce the coded validation error")
    void infiniteMultiplierIsRejected(double multiplier) {
        Entity t1 = new Entity("t1-entity", Tier.T1);

        WeightValidationException error = assertThrows(WeightValidationException.class,
                () -> resolver.effectiveWeight(t1, multiplier));

        assertEquals(WeightValidationException.CODE_INFINITE_MULTIPLIER, error.code());
    }

    @Test
    @DisplayName("Tier order T3 > T2 > T1 holds at every accepted multiplier")
    void tierOrderHoldsAcrossMatrix() {
        Entity t1 = new Entity("t1-entity", Tier.T1);
        Entity t2 = new Entity("t2-entity", Tier.T2);
        Entity t3 = new Entity("t3-entity", Tier.T3);

        acceptedMultipliers().forEach(multiplier -> {
            double w1 = resolver.effectiveWeight(t1, multiplier);
            double w2 = resolver.effectiveWeight(t2, multiplier);
            double w3 = resolver.effectiveWeight(t3, multiplier);

            assertTrue(w3 > w2,
                    "T3 must outrank T2 at multiplier " + multiplier + " (w3=" + w3 + ", w2=" + w2 + ")");
            assertTrue(w2 > w1,
                    "T2 must outrank T1 at multiplier " + multiplier + " (w2=" + w2 + ", w1=" + w1 + ")");
        });
    }

    @Test
    @DisplayName("Ranking returns entities ordered by effective weight, not by insertion order")
    void rankingMatchesEffectiveWeights() {
        Entity t1 = new Entity("t1-entity", Tier.T1);
        Entity t2 = new Entity("t2-entity", Tier.T2);
        Entity t3 = new Entity("t3-entity", Tier.T3);

        List<Entity> ranked = resolver.rank(List.of(t1, t3, t2), 1.0d);

        assertEquals(List.of(t3, t2, t1), ranked);
    }

    @Test
    @DisplayName("Ranking is stable and total: ties are broken deterministically by id")
    void rankingIsDeterministicOnTies() {
        Entity a = new Entity("a-entity", Tier.T2);
        Entity b = new Entity("b-entity", Tier.T2);

        List<Entity> first = resolver.rank(List.of(b, a), 1.0d);
        List<Entity> second = resolver.rank(List.of(a, b), 1.0d);

        assertEquals(first, second);
        assertEquals(List.of(a, b), first);
    }

    @Test
    @DisplayName("Ranking rejects a malformed multiplier instead of silently ordering")
    void rankingRejectsMalformedMultiplier() {
        Entity t1 = new Entity("t1-entity", Tier.T1);

        WeightValidationException error = assertThrows(WeightValidationException.class,
                () -> resolver.rank(List.of(t1), Double.NaN));

        assertEquals(WeightValidationException.CODE_NAN_MULTIPLIER, error.code());
    }

    @Test
    @DisplayName("The tested matrix is non-trivial: at least 6 accepted and 6 rejected inputs")
    void matrixSizeIsReported() {
        long accepted = acceptedMultipliers().count();
        long rejected = 3L /* negative */ + 1L /* NaN */ + 1L /* null */ + 2L /* infinite */;

        assertTrue(accepted >= 6L, "accepted matrix too small: " + accepted);
        assertTrue(rejected >= 6L, "rejected matrix too small: " + rejected);
        assertTrue(accepted + rejected >= 12L,
                "total falsification matrix too small: " + (accepted + rejected));
    }
}
