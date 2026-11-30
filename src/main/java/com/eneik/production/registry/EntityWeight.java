package com.eneik.production.registry;

import java.util.Objects;

/**
 * The weight metadata carried by a registered entity: its tier plus the base and maximum weight
 * resolved from the single tier table.
 */
public final class EntityWeight {

    private final String entityCode;
    private final Tier tier;
    private final double baseWeight;
    private final double maxWeight;

    private EntityWeight(String entityCode, Tier tier, double baseWeight, double maxWeight) {
        this.entityCode = entityCode;
        this.tier = tier;
        this.baseWeight = baseWeight;
        this.maxWeight = maxWeight;
    }

    /**
     * Resolves the weight metadata for an entity from the tier table.
     *
     * @throws TierConfigurationException naming only the entity code when the tier is unknown or
     *                                    the resolved base weight exceeds the resolved maximum
     */
    public static EntityWeight resolve(String entityCode, String tierName, TierWeightTable table) {
        Objects.requireNonNull(entityCode, "entityCode");
        Objects.requireNonNull(table, "table");
        Tier tier = parseTier(entityCode, tierName);
        TierWeight weight = table.require(tier);
        if (weight.baseWeight() > weight.maxWeight()) {
            throw new TierConfigurationException(
                    "entity " + entityCode + " has base weight above its own maximum");
        }
        return new EntityWeight(entityCode, tier, weight.baseWeight(), weight.maxWeight());
    }

    private static Tier parseTier(String entityCode, String tierName) {
        if (tierName == null) {
            throw new TierConfigurationException("entity " + entityCode + " has no tier");
        }
        for (Tier tier : Tier.values()) {
            if (tier.name().equals(tierName)) {
                return tier;
            }
        }
        throw new TierConfigurationException("entity " + entityCode + " has unknown tier");
    }

    public String entityCode() {
        return entityCode;
    }

    public Tier tier() {
        return tier;
    }

    public double baseWeight() {
        return baseWeight;
    }

    public double maxWeight() {
        return maxWeight;
    }
}
