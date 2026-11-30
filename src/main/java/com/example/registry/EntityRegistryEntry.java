package com.example.registry;

/**
 * A single coded entity. Deliberately carries no real-name field: the leak
 * guarantee is structural, not a filter applied after the fact.
 */
public record EntityRegistryEntry(
        String code,
        String slot,
        String tier,
        double baseWeight,
        double maxWeight) {

    public double effectiveWeight(double runtimeMultiplier) {
        double scaled = baseWeight * runtimeMultiplier;
        return Math.min(maxWeight, scaled);
    }
}
