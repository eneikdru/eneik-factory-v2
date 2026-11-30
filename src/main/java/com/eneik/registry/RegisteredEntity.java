package com.eneik.registry;

import java.math.BigDecimal;
import java.util.Objects;

/**
 * An entity from the ontology registry, carrying its tier, base weight and
 * maximum weight resolved from the single tier table.
 */
public final class RegisteredEntity {

    private final String entityCode;
    private final String tierCode;
    private final BigDecimal baseWeight;
    private final BigDecimal maxWeight;

    public RegisteredEntity(String entityCode, String tierCode, BigDecimal baseWeight, BigDecimal maxWeight) {
        this.entityCode = Objects.requireNonNull(entityCode, "entityCode");
        this.tierCode = Objects.requireNonNull(tierCode, "tierCode");
        this.baseWeight = Objects.requireNonNull(baseWeight, "baseWeight");
        this.maxWeight = Objects.requireNonNull(maxWeight, "maxWeight");
    }

    public String entityCode() {
        return entityCode;
    }

    public String tierCode() {
        return tierCode;
    }

    public BigDecimal baseWeight() {
        return baseWeight;
    }

    public BigDecimal maxWeight() {
        return maxWeight;
    }

    /**
     * Effective weight = min(max_weight, base_weight * runtime_multiplier).
     * The max_weight ceiling is what makes T1 never exceed 1.5 under any multiplier.
     */
    public BigDecimal effectiveWeight(BigDecimal runtimeMultiplier) {
        Objects.requireNonNull(runtimeMultiplier, "runtimeMultiplier");
        BigDecimal scaled = baseWeight.multiply(runtimeMultiplier);
        return scaled.compareTo(maxWeight) < 0 ? scaled : maxWeight;
    }

    @Override
    public String toString() {
        return "RegisteredEntity{" + entityCode + ", tier=" + tierCode
                + ", base=" + baseWeight + ", max=" + maxWeight + '}';
    }
}
