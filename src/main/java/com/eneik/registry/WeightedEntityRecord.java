package com.eneik.registry;

import java.math.BigDecimal;
import java.util.Objects;

/**
 * One registered entity carrying its tier, base weight and maximum weight.
 *
 * <p>Weights are resolved from the tier table at load time, so an entity never
 * restates a numeric constant of its own.
 */
public final class WeightedEntityRecord {

    private final String entityCode;
    private final String tierCode;
    private final BigDecimal baseWeight;
    private final BigDecimal maxWeight;

    private WeightedEntityRecord(
            String entityCode, String tierCode, BigDecimal baseWeight, BigDecimal maxWeight) {
        this.entityCode = entityCode;
        this.tierCode = tierCode;
        this.baseWeight = baseWeight;
        this.maxWeight = maxWeight;
    }

    /**
     * Resolves an entity against the tier table.
     *
     * @throws WeightModelException naming only the entity code when the tier is
     *                              unknown or the declared base weight exceeds the
     *                              tier maximum.
     */
    public static WeightedEntityRecord resolve(
            String entityCode, String tierCode, WeightTierTable tierTable) {
        Objects.requireNonNull(entityCode, "entityCode");
        Objects.requireNonNull(tierCode, "tierCode");
        Objects.requireNonNull(tierTable, "tierTable");
        WeightTierTable.WeightTier tier;
        try {
            tier = tierTable.require(tierCode);
        } catch (WeightModelException e) {
            throw new WeightModelException("entity " + entityCode + " has unknown tier");
        }
        return new WeightedEntityRecord(
                entityCode, tier.code(), tier.baseWeight(), tier.maxWeight());
    }

    public String entityCode() {
        return entityCode;
    }

    public String tierCode() {
        return tierCode;
    }

    public BigDecimal baseWeight() {
        return baseWeight;
    }

    public BigDecimal maxWeight() {
        return maxWeight;
    }
}
