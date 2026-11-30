package com.eneik.registry;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * In-memory view of the weight_tier table. This is the ONLY place tier weights
 * are held at runtime; every consumer reads through it.
 */
public final class WeightTierTable {

    private final Map<String, WeightTier> tiers;

    private WeightTierTable(Map<String, WeightTier> tiers) {
        this.tiers = tiers;
    }

    public static WeightTierTable of(Collection<WeightTier> rows) {
        Map<String, WeightTier> byCode = new LinkedHashMap<>();
        for (WeightTier row : rows) {
            byCode.put(row.tierCode(), row);
        }
        return new WeightTierTable(byCode);
    }

    public WeightTier require(String tierCode) {
        WeightTier tier = tiers.get(tierCode);
        if (tier == null) {
            throw new IllegalStateException("unknown tier: " + tierCode);
        }
        return tier;
    }

    public boolean contains(String tierCode) {
        return tiers.containsKey(tierCode);
    }

    /**
     * Startup validation: the tier table must be internally consistent and
     * must preserve T3 > T2 > T1 on both base and max weight.
     */
    public void validateAtStartup() {
        for (WeightTier tier : tiers.values()) {
            if (tier.baseWeight().compareTo(BigDecimal.ZERO) <= 0
                    || tier.maxWeight().compareTo(BigDecimal.ZERO) <= 0) {
                throw new IllegalStateException("tier weights must be positive: " + tier.tierCode());
            }
            if (tier.baseWeight().compareTo(tier.maxWeight()) > 0) {
                throw new IllegalStateException("tier base exceeds max: " + tier.tierCode());
            }
        }
        requireOrdering("T3", "T2");
        requireOrdering("T2", "T1");
    }

    private void requireOrdering(String higher, String lower) {
        WeightTier h = require(higher);
        WeightTier l = require(lower);
        if (h.baseWeight().compareTo(l.baseWeight()) <= 0
                || h.maxWeight().compareTo(l.maxWeight()) <= 0) {
            throw new IllegalStateException("tier ordering violated: " + higher + " must outrank " + lower);
        }
    }
}
