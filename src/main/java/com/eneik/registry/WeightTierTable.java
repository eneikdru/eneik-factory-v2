package com.eneik.registry;

import java.math.BigDecimal;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * The single in-memory view of the canonical tier weight table.
 *
 * <p>The numeric constants live in exactly one place: the Flyway seed of
 * {@code weight_tier}. This class only carries values read from that source and
 * refuses to construct a table that contradicts the canonical ordering.
 */
public final class WeightTierTable {

    private final Map<String, WeightTier> tiers;

    private WeightTierTable(Map<String, WeightTier> tiers) {
        this.tiers = Collections.unmodifiableMap(new LinkedHashMap<>(tiers));
    }

    /**
     * Builds a validated tier table.
     *
     * @throws WeightModelException when a required tier is missing, an unknown
     *                              tier is present, or the values contradict the
     *                              canonical T3 &gt; T2 &gt; T1 ordering.
     */
    public static WeightTierTable of(Map<String, WeightTier> tiers) {
        Objects.requireNonNull(tiers, "tiers");
        for (String required : WeightTier.CANONICAL_CODES) {
            if (!tiers.containsKey(required)) {
                throw new WeightModelException("missing tier definition: " + required);
            }
        }
        for (String code : tiers.keySet()) {
            if (!WeightTier.CANONICAL_CODES.contains(code)) {
                throw new WeightModelException("unknown tier definition: " + code);
            }
        }
        WeightTier t1 = tiers.get("T1");
        WeightTier t2 = tiers.get("T2");
        WeightTier t3 = tiers.get("T3");
        if (t1.baseWeight().compareTo(t2.baseWeight()) >= 0
                || t2.baseWeight().compareTo(t3.baseWeight()) >= 0) {
            throw new WeightModelException("tier base weights violate T3 > T2 > T1 ordering");
        }
        if (t1.maxWeight().compareTo(t2.maxWeight()) >= 0
                || t2.maxWeight().compareTo(t3.maxWeight()) >= 0) {
            throw new WeightModelException("tier maximum weights violate T3 > T2 > T1 ordering");
        }
        return new WeightTierTable(tiers);
    }

    public WeightTier require(String tierCode) {
        WeightTier tier = tiers.get(tierCode);
        if (tier == null) {
            throw new WeightModelException("unknown tier: " + tierCode);
        }
        return tier;
    }

    public Map<String, WeightTier> tiers() {
        return tiers;
    }

    /** Immutable value object for one row of {@code weight_tier}. */
    public static final class WeightTier {

        static final java.util.List<String> CANONICAL_CODES =
                java.util.List.of("T1", "T2", "T3");

        private final String code;
        private final BigDecimal baseWeight;
        private final BigDecimal maxWeight;

        public WeightTier(String code, BigDecimal baseWeight, BigDecimal maxWeight) {
            this.code = Objects.requireNonNull(code, "code");
            this.baseWeight = Objects.requireNonNull(baseWeight, "baseWeight");
            this.maxWeight = Objects.requireNonNull(maxWeight, "maxWeight");
            if (baseWeight.signum() <= 0 || maxWeight.signum() <= 0) {
                throw new WeightModelException("tier " + code + " has non-positive weight");
            }
            if (baseWeight.compareTo(maxWeight) > 0) {
                throw new WeightModelException("tier " + code + " base weight exceeds its maximum");
            }
        }

        public String code() {
            return code;
        }

        public BigDecimal baseWeight() {
            return baseWeight;
        }

        public BigDecimal maxWeight() {
            return maxWeight;
        }
    }
}
