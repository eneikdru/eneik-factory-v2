package com.eneik.production.registry;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * The single in-memory source of tier weight metadata, loaded from the
 * entity_weight_tier table. Validates the table at startup so that a
 * configuration contradicting the canonical tier values fails fast.
 */
public final class EntityWeightTierTable {

    private static final Map<String, BigDecimal[]> CANONICAL = Map.of(
            "T1", new BigDecimal[] {new BigDecimal("1.0"), new BigDecimal("1.5")},
            "T2", new BigDecimal[] {new BigDecimal("2.5"), new BigDecimal("4.0")},
            "T3", new BigDecimal[] {new BigDecimal("5.0"), new BigDecimal("8.0")});

    private final Map<String, EntityWeightTier> tiers;

    private EntityWeightTierTable(Map<String, EntityWeightTier> tiers) {
        this.tiers = tiers;
    }

    /**
     * Builds the table from raw rows and validates it. Throws
     * IllegalStateException on any contradiction with the canonical values.
     */
    public static EntityWeightTierTable load(Collection<EntityWeightTier> rows) {
        Objects.requireNonNull(rows, "rows");
        Map<String, EntityWeightTier> byCode = new LinkedHashMap<>();
        for (EntityWeightTier row : rows) {
            if (byCode.put(row.tierCode(), row) != null) {
                throw new IllegalStateException(
                        "Duplicate tier configuration: " + row.tierCode());
            }
        }
        for (Map.Entry<String, BigDecimal[]> expected : CANONICAL.entrySet()) {
            EntityWeightTier actual = byCode.get(expected.getKey());
            if (actual == null) {
                throw new IllegalStateException(
                        "Missing tier configuration: " + expected.getKey());
            }
            if (actual.baseWeight().compareTo(expected.getValue()[0]) != 0
                    || actual.maxWeight().compareTo(expected.getValue()[1]) != 0) {
                throw new IllegalStateException(
                        "Tier configuration contradicts canonical values: "
                                + expected.getKey());
            }
        }
        if (byCode.size() != CANONICAL.size()) {
            throw new IllegalStateException("Unexpected tier configuration rows");
        }
        return new EntityWeightTierTable(byCode);
    }

    public EntityWeightTier require(String tierCode) {
        EntityWeightTier tier = tiers.get(tierCode);
        if (tier == null) {
            throw new IllegalArgumentException("Unknown tier: " + tierCode);
        }
        return tier;
    }
}
