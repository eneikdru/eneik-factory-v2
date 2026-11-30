package com.example.registry;

import java.util.Objects;

/**
 * A registered entity carrying its tier, base weight and maximum weight taken
 * from the single tier table.
 */
public final class RegisteredEntity {

    private final String code;
    private final String tier;
    private final double baseWeight;
    private final double maxWeight;

    public RegisteredEntity(String code, String tier, double baseWeight, double maxWeight) {
        this.code = Objects.requireNonNull(code, "code must not be null");
        this.tier = Objects.requireNonNull(tier, "tier must not be null");
        this.baseWeight = baseWeight;
        this.maxWeight = maxWeight;
    }

    public String code() {
        return code;
    }

    public String tier() {
        return tier;
    }

    public double baseWeight() {
        return baseWeight;
    }

    public double maxWeight() {
        return maxWeight;
    }

    /**
     * Effective weight = min(max_weight, base_weight * runtime_multiplier).
     */
    public double effectiveWeight(double runtimeMultiplier) {
        return Math.min(maxWeight, baseWeight * runtimeMultiplier);
    }
}
