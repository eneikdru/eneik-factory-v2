package com.eneik.production.registry;

/**
 * One registered entity carrying its tier and the weights resolved from the
 * single tier table.
 */
public record RegisteredEntity(String code, String tier, double baseWeight, double maxWeight) {

    public RegisteredEntity {
        if (code == null || code.isBlank()) {
            throw new WeightModelException("entity code is missing");
        }
    }

    /**
     * Effective weight for a runtime multiplier, clamped to the tier ceiling.
     * T1 can never exceed its max weight of 1.5 under any multiplier.
     */
    public double effectiveWeight(double runtimeMultiplier) {
        if (runtimeMultiplier < 0.0) {
            throw new WeightModelException("entity " + code + " has negative runtime multiplier");
        }
        return Math.min(maxWeight, baseWeight * runtimeMultiplier);
    }
}
