package com.eneik.production.registry;

import java.math.BigDecimal;
import java.util.Objects;

/**
 * A registered entity carrying its tier, base weight and maximum weight
 * resolved from the single tier table.
 */
public final class WeightedEntity {

    private final String entityCode;
    private final EntityWeightTier tier;

    private WeightedEntity(String entityCode, EntityWeightTier tier) {
        this.entityCode = entityCode;
        this.tier = tier;
    }

    /**
     * Resolves an entity against the tier table. Any unknown tier or a base
     * weight above the tier maximum fails with a deterministic error naming
     * the entity code only.
     */
    public static WeightedEntity resolve(
            String entityCode, String tierCode, EntityWeightTierTable table) {
        Objects.requireNonNull(entityCode, "entityCode");
        Objects.requireNonNull(tierCode, "tierCode");
        Objects.requireNonNull(table, "table");
        EntityWeightTier tier;
        try {
            tier = table.require(tierCode);
        } catch (IllegalArgumentException unknownTier) {
            throw new IllegalArgumentException(
                    "Invalid weight metadata for entity: " + entityCode);
        }
        if (tier.baseWeight().compareTo(tier.maxWeight()) > 0) {
            throw new IllegalArgumentException(
                    "Invalid weight metadata for entity: " + entityCode);
        }
        return new WeightedEntity(entityCode, tier);
    }

    public String entityCode() {
        return entityCode;
    }

    public String tierCode() {
        return tier.tierCode();
    }

    public BigDecimal baseWeight() {
        return tier.baseWeight();
    }

    public BigDecimal maxWeight() {
        return tier.maxWeight();
    }

    /**
     * effective_weight = min(max_weight, base_weight * runtime_multiplier).
     * The T1 hard ceiling is enforced by max_weight itself.
     */
    public BigDecimal effectiveWeight(BigDecimal runtimeMultiplier) {
        Objects.requireNonNull(runtimeMultiplier, "runtimeMultiplier");
        BigDecimal scaled = baseWeight().multiply(runtimeMultiplier);
        return scaled.min(maxWeight());
    }
}
