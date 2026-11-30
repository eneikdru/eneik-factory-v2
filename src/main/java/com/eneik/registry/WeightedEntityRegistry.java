package com.eneik.registry;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Resolves effective weights as min(max_weight, base_weight * runtime_multiplier).
 *
 * <p>The hard ceiling is enforced by construction: the result of {@link #resolve} is
 * always {@code <= definition.maxWeight()}, so a T1 entity can never exceed 1.5.
 * Malformed multipliers are rejected with a coded {@link WeightValidationException}.
 */
public final class WeightedEntityRegistry {

    private final Map<String, EntityDefinition> definitions;

    public WeightedEntityRegistry(List<EntityDefinition> definitions) {
        Objects.requireNonNull(definitions, "definitions");
        Map<String, EntityDefinition> byId = new LinkedHashMap<>();
        for (EntityDefinition definition : definitions) {
            if (byId.put(definition.id(), definition) != null) {
                throw new IllegalArgumentException("duplicate entity id: " + definition.id());
            }
        }
        this.definitions = Collections.unmodifiableMap(byId);
    }

    public EntityDefinition definition(String id) {
        EntityDefinition definition = definitions.get(id);
        if (definition == null) {
            throw new IllegalArgumentException("unknown entity id: " + id);
        }
        return definition;
    }

    /**
     * Resolves the effective weight for an entity.
     *
     * @throws WeightValidationException if the multiplier is null, non-numeric, negative or non-finite
     */
    public double resolve(String id, Double runtimeMultiplier) {
        EntityDefinition definition = definition(id);
        return resolve(definition, runtimeMultiplier);
    }

    public double resolve(EntityDefinition definition, Double runtimeMultiplier) {
        Objects.requireNonNull(definition, "definition");
        if (runtimeMultiplier == null) {
            throw new WeightValidationException(
                    WeightValidationException.Code.MULTIPLIER_NULL, "runtime multiplier is null");
        }
        double multiplier = runtimeMultiplier;
        if (Double.isNaN(multiplier)) {
            throw new WeightValidationException(
                    WeightValidationException.Code.MULTIPLIER_NOT_A_NUMBER, "runtime multiplier is NaN");
        }
        if (Double.isInfinite(multiplier)) {
            throw new WeightValidationException(
                    WeightValidationException.Code.MULTIPLIER_NOT_FINITE, "runtime multiplier is infinite");
        }
        if (multiplier < 0.0) {
            throw new WeightValidationException(
                    WeightValidationException.Code.MULTIPLIER_NEGATIVE, "runtime multiplier is negative");
        }
        double raw = definition.baseWeight() * multiplier;
        if (Double.isNaN(raw)) {
            throw new WeightValidationException(
                    WeightValidationException.Code.MULTIPLIER_NOT_A_NUMBER, "effective weight is NaN");
        }
        return Math.min(definition.maxWeight(), raw);
    }

    /**
     * Ranks all entities by effective weight, descending, ties broken by id for determinism.
     */
    public List<RankedEntity> rank(Double runtimeMultiplier) {
        List<RankedEntity> ranked = new ArrayList<>(definitions.size());
        for (EntityDefinition definition : definitions.values()) {
            ranked.add(new RankedEntity(definition.id(), definition.tier(), resolve(definition, runtimeMultiplier)));
        }
        ranked.sort(Comparator.comparingDouble(RankedEntity::effectiveWeight).reversed()
                .thenComparing(RankedEntity::id));
        return ranked;
    }

    public static final class RankedEntity {
        private final String id;
        private final Tier tier;
        private final double effectiveWeight;

        RankedEntity(String id, Tier tier, double effectiveWeight) {
            this.id = id;
            this.tier = tier;
            this.effectiveWeight = effectiveWeight;
        }

        public String id() {
            return id;
        }

        public Tier tier() {
            return tier;
        }

        public double effectiveWeight() {
            return effectiveWeight;
        }
    }
}
