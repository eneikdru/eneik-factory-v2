package com.eneik.registry.weight;

/**
 * A registered entity carrying its tier, base weight and maximum weight resolved from the single
 * tier weight table.
 */
public record WeightedEntity(String code, WeightTier tier, double baseWeight, double maxWeight) {

    public WeightedEntity {
        if (code == null || code.isBlank()) {
            throw new WeightModelException("entity code must not be blank");
        }
        if (tier == null) {
            throw new WeightModelException("entity " + code + " has no tier");
        }
        if (baseWeight > maxWeight) {
            throw new WeightModelException("entity " + code + " has base weight " + baseWeight
                    + " above its maximum weight " + maxWeight);
        }
    }
}
