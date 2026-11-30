package com.example.registry;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Loads and validates the tier table at startup.
 *
 * Validation is deterministic and fails fast: a contradiction between the
 * configured tiers and the required ordering T3 > T2 > T1 (by base and by max)
 * aborts startup. Entity-level errors name only the entity code.
 */
public final class WeightTierRegistry {

    private final Map<String, WeightTier> tiers;

    private WeightTierRegistry(Map<String, WeightTier> tiers) {
        this.tiers = Map.copyOf(tiers);
    }

    /**
     * Builds a registry from the loaded tier rows and asserts the required
     * ordering. Throws IllegalStateException on any contradiction.
     */
    public static WeightTierRegistry load(Collection<WeightTier> rows) {
        Objects.requireNonNull(rows, "rows");
        Map<String, WeightTier> byCode = new LinkedHashMap<>();
        for (WeightTier row : rows) {
            WeightTier previous = byCode.put(row.tierCode(), row);
            if (previous != null) {
                throw new IllegalStateException("duplicate tier definition: " + row.tierCode());
            }
        }
        for (String required : new String[] {"T1", "T2", "T3"}) {
            if (!byCode.containsKey(required)) {
                throw new IllegalStateException("missing tier definition: " + required);
            }
        }
        WeightTier t1 = byCode.get("T1");
        WeightTier t2 = byCode.get("T2");
        WeightTier t3 = byCode.get("T3");
        requireStrictlyGreater(t3, t2);
        requireStrictlyGreater(t2, t1);
        return new WeightTierRegistry(byCode);
    }

    private static void requireStrictlyGreater(WeightTier higher, WeightTier lower) {
        if (higher.baseWeight().compareTo(lower.baseWeight()) <= 0
                || higher.maxWeight().compareTo(lower.maxWeight()) <= 0) {
            throw new IllegalStateException(
                    "tier ordering violated: " + higher.tierCode() + " must outrank " + lower.tierCode());
        }
    }

    public WeightTier require(String tierCode) {
        WeightTier tier = tiers.get(tierCode);
        if (tier == null) {
            throw new IllegalStateException("unknown tier: " + tierCode);
        }
        return tier;
    }

    /**
     * Resolves an entity's effective weight. The error message names only the
     * entity code, never the offending value, per the deterministic-error rule.
     */
    public BigDecimal effectiveWeight(String entityCode, String tierCode, BigDecimal runtimeMultiplier) {
        WeightTier tier = tiers.get(tierCode);
        if (tier == null) {
            throw new IllegalStateException("invalid weight metadata for entity: " + entityCode);
        }
        try {
            return tier.effectiveWeight(runtimeMultiplier);
        } catch (IllegalArgumentException e) {
            throw new IllegalStateException("invalid weight metadata for entity: " + entityCode);
        }
    }
}
