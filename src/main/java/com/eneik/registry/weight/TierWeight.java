package com.eneik.registry.weight;

/**
 * One row of the tier weight table: a tier together with its base weight and hard maximum weight.
 */
public record TierWeight(WeightTier tier, double baseWeight, double maxWeight) {

    public TierWeight {
        if (tier == null) {
            throw new WeightModelException("tier must not be null");
        }
    }
}
