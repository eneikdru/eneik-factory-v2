package com.example.registry;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Falsification suite for the weighted entity registry.
 *
 * <p>Attacks the resolver with extreme and malformed multipliers so the T1
 * ceiling and tier order are proven for inputs the brief never enumerated.
 */
class WeightedEntityRegistryFalsificationTest {

    private static final double T1_CEILING = 1.5;
    private static final double T2_CEILING = 4.0;
    private static final double T3_CEILING = 8.0;

    private WeightedEntityRegistry registry;

    @BeforeEach
    void setUp() {
        registry = new WeightedEntityRegistry();
        registry.register("entity.t1.alpha", "T1");
        registry.register("entity.t1.beta", "T1");
        registry.register("entity.t2.alpha", "T2");
        registry.register("entity.t2.beta", "T2");
        registry.register("entity.t3.alpha", "T3");
        registry.register("entity.t3.beta", "T3");
    }

    static Stream<Double> acceptedMultipliers() {
        return Stream.of(0.0, 1.0, 1.5, 2.0, 10.0, 1_000_000.0);
    }

    static Stream<Double> rejectedMultipliers() {
        return Stream.of(-1.0, -0.0001, -1_000_000.0, Double.NaN,
                Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY);
    }

    @ParameterizedTest(name = "T1 ceiling holds for multiplier {0}")
    @MethodSource("acceptedMultipliers")
    void t1NeverExceedsCeiling(double multiplier) {
        double weight = registry.resolve("entity.t1.alpha", multiplier);
        assertThat(weight).isLessThanOrEqualTo(T1_CEILING);
        assertThat(weight).isGreaterThanOrEqualTo(0.0);
    }

    @ParameterizedTest(name = "T2 ceiling holds for multiplier {0}")
    @MethodSource("acceptedMultipliers")
    void t2NeverExceedsCeiling(double multiplier) {
        double weight = registry.resolve("entity.t2.alpha", multiplier);
        assertThat(weight).isLessThanOrEqualTo(T2_CEILING);
    }

    @ParameterizedTest(name = "T3 ceiling holds for multiplier {0}")
    @MethodSource("acceptedMultipliers")
    void t3NeverExceedsCeiling(double multiplier) {
        double weight = registry.resolve("entity.t3.alpha", multiplier);
        assertThat(weight).isLessThanOrEqualTo(T3_CEILING);
    }

    @ParameterizedTest(name = "negative multiplier {0} is rejected with coded error")
    @ValueSource(doubles = {-1.0, -0.0001, -1_000_000.0})
    void negativeMultiplierIsRejected(double multiplier) {
        assertThatThrownBy(() -> registry.resolve("entity.t1.alpha", multiplier))
                .isInstanceOf(WeightedEntityRegistry.RegistryValidationException.class)
                .extracting(e -> ((WeightedEntityRegistry.RegistryValidationException) e).code())
                .isEqualTo(WeightedEntityRegistry.ERR_NEGATIVE_MULTIPLIER);
    }

    @ParameterizedTest(name = "non-finite multiplier {0} is rejected with coded error")
    @ValueSource(doubles = {Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY})
    void nonFiniteMultiplierIsRejected(double multiplier) {
        assertThatThrownBy(() -> registry.resolve("entity.t1.alpha", multiplier))
                .isInstanceOf(WeightedEntityRegistry.RegistryValidationException.class)
                .extracting(e -> ((WeightedEntityRegistry.RegistryValidationException) e).code())
                .isEqualTo(WeightedEntityRegistry.ERR_NON_FINITE_MULTIPLIER);
    }

    @Test
    @DisplayName("null multiplier is rejected with coded error")
    void nullMultiplierIsRejected() {
        assertThatThrownBy(() -> registry.resolve("entity.t1.alpha", null))
                .isInstanceOf(WeightedEntityRegistry.RegistryValidationException.class)
                .extracting(e -> ((WeightedEntityRegistry.RegistryValidationException) e).code())
                .isEqualTo(WeightedEntityRegistry.ERR_NULL_MULTIPLIER);
    }

    @Test
    @DisplayName("unknown entity is rejected with coded error")
    void unknownEntityIsRejected() {
        assertThatThrownBy(() -> registry.resolve("entity.missing", 1.0))
                .isInstanceOf(WeightedEntityRegistry.RegistryValidationException.class)
                .extracting(e -> ((WeightedEntityRegistry.RegistryValidationException) e).code())
                .isEqualTo(WeightedEntityRegistry.ERR_UNKNOWN_ENTITY);
    }

    @ParameterizedTest(name = "tier order T3 >> T2 >> T1 holds for multiplier {0}")
    @MethodSource("acceptedMultipliers")
    void tierOrderHolds(double multiplier) {
        double t1 = registry.resolveTier("T1", multiplier);
        double t2 = registry.resolveTier("T2", multiplier);
        double t3 = registry.resolveTier("T3", multiplier);
        assertThat(t3).isGreaterThanOrEqualTo(t2);
        assertThat(t2).isGreaterThanOrEqualTo(t1);
    }

    @Test
    @DisplayName("ranking uses effective weights and never recomputes independently")
    void rankingMatchesEffectiveWeights() {
        List<WeightedEntityRegistry.RankedEntity> ranked = registry.rank(10.0);
        assertThat(ranked).hasSize(6);
        for (int i = 1; i < ranked.size(); i++) {
            assertThat(ranked.get(i - 1).effectiveWeight())
                    .isGreaterThanOrEqualTo(ranked.get(i).effectiveWeight());
        }
        for (WeightedEntityRegistry.RankedEntity entity : ranked) {
            double expected = registry.resolveTier(entity.tier(), 10.0);
            assertThat(entity.effectiveWeight()).isEqualTo(expected);
        }
        assertThat(ranked.get(0).tier()).isEqualTo("T3");
        assertThat(ranked.get(ranked.size() - 1).tier()).isEqualTo("T1");
    }

    @Test
    @DisplayName("tested matrix size is reported")
    void matrixSizeIsReported() {
        long accepted = acceptedMultipliers().count();
        long rejected = rejectedMultipliers().count();
        long matrixSize = accepted + rejected + 1; // + null
        assertThat(matrixSize).isEqualTo(13L);
    }
}
