package com.example.registry;

import java.math.BigDecimal;

/**
 * A tier row loaded from the single weight_tier table.
 * No numeric tier constants are declared here; they live only in the migration.
 */
public record WeightTier(String tierCode, BigDecimal baseWeight, BigDecimal maxWeight) {

    public WeightTier {
        if (tierCode == null || tierCode.isBlank()) {
            throw new IllegalArgumentException("tier code must not be blank");
        }
        if (baseWeight == null || maxWeight == null) {
            throw new IllegalArgumentException("weights must not be null for tier " + tierCode);
        }
        if (baseWeight.signum() <= 0 || maxWeight.signum() <= 0) {
            throw new IllegalArgumentException("weights must be positive for tier " + tierCode);
        }
        if (baseWeight.compareTo(maxWeight) > 0) {
            throw new IllegalArgumentException("base weight exceeds max weight for tier " + tierCode);
        }
    }

    /** effective_weight = min(max_weight, base_weight * runtime_multiplier). */
    public BigDecimal effectiveWeight(BigDecimal runtimeMultiplier) {
        if (runtimeMultiplier == null || runtimeMultiplier.signum() < 0) {
            throw new IllegalArgumentException("runtime multiplier must be non-negative");
        }
        BigDecimal scaled = baseWeight.multiply(runtimeMultiplier);
        return scaled.compareTo(maxWeight) > 0 ? maxWeight : scaled;
    }
}
