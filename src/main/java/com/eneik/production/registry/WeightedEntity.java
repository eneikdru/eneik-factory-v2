package com.eneik.production.registry;

import java.math.BigDecimal;
import java.util.Objects;

/**
 * A registered entity carrying its tier, base weight and maximum weight taken
 * from the single tier table.
 */
public final class WeightedEntity {

    private final String code;
    private final WeightTier tier;
    private final BigDecimal baseWeight;
    private final BigDecimal maxWeight;

    private WeightedEntity(String code, WeightTier tier) {
        this.code = code;
        this.tier = tier;
        this.baseWeight = tier.baseWeight();
        this.maxWeight = tier.maxWeight();
    }

    /**
     * Ingests an entity from its code and tier code. Fails with a deterministic
     * error naming the entity code only when the tier is unknown or the base
     * weight exceeds the entity's own maximum.
     */
    public static WeightedEntity ingest(String entityCode, String tierCode) {
        Objects.requireNonNull(entityCode, "entityCode");
        WeightTier tier = WeightTier.fromCode(tierCode);
        if (tier == null) {
            throw new IllegalArgumentException(
                    "Unknown tier for entity " + entityCode);
        }
        if (tier.baseWeight().compareTo(tier.maxWeight()) > 0) {
            throw new IllegalArgumentException(
                    "Base weight exceeds maximum for entity " + entityCode);
        }
        return new WeightedEntity(entityCode, tier);
    }

    public String code() {
        return code;
    }

    public WeightTier tier() {
        return tier;
    }

    public BigDecimal baseWeight() {
        return baseWeight;
    }

    public BigDecimal maxWeight() {
        return maxWeight;
    }

    /**
     * Effective weight = min(max_weight, base_weight * runtime_multiplier).
     * The hard ceiling is enforced by the min() against maxWeight, so T1 can
     * never exceed 1.5 under any runtime multiplier.
     */
    public BigDecimal effectiveWeight(BigDecimal runtimeMultiplier) {
        Objects.requireNonNull(runtimeMultiplier, "runtimeMultiplier");
        BigDecimal scaled = baseWeight.multiply(runtimeMultiplier);
        return scaled.compareTo(maxWeight) < 0 ? scaled : maxWeight;
    }
}
