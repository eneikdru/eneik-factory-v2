package com.eneik.production.registry;

/** Immutable base/max weight pair for one tier. */
public record TierWeight(String tier, double baseWeight, double maxWeight) {

    public TierWeight {
        if (tier == null || tier.isBlank()) {
            throw new WeightModelException("tier name is missing");
        }
        if (baseWeight < 0.0) {
            throw new WeightModelException("tier " + tier + " has negative base weight");
        }
        if (maxWeight < baseWeight) {
            throw new WeightModelException("tier " + tier + " has max weight below base weight");
        }
    }
}
