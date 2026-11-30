package com.eneik.production.registry;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Single source of truth for tier base/max weights.
 *
 * <p>The numeric constants for T1/T2/T3 live here and nowhere else. Any other
 * code that needs a tier weight must read it from this table.
 */
public final class TierTable {

    public static final String T1 = "T1";
    public static final String T2 = "T2";
    public static final String T3 = "T3";

    /** Immutable tier definition: base weight and maximum weight. */
    public static final class Tier {
        private final String code;
        private final double baseWeight;
        private final double maxWeight;

        public Tier(String code, double baseWeight, double maxWeight) {
            this.code = code;
            this.baseWeight = baseWeight;
            this.maxWeight = maxWeight;
        }

        public String code() {
            return code;
        }

        public double baseWeight() {
            return baseWeight;
        }

        public double maxWeight() {
            return maxWeight;
        }
    }

    private static final Map<String, Tier> TIERS;

    static {
        Map<String, Tier> tiers = new LinkedHashMap<>();
        tiers.put(T1, new Tier(T1, 1.0d, 1.5d));
        tiers.put(T2, new Tier(T2, 2.5d, 4.0d));
        tiers.put(T3, new Tier(T3, 5.0d, 8.0d));
        TIERS = Collections.unmodifiableMap(tiers);
    }

    private TierTable() {
    }

    public static Map<String, Tier> tiers() {
        return TIERS;
    }

    public static Tier require(String code) {
        Tier tier = TIERS.get(code);
        if (tier == null) {
            throw new IllegalArgumentException("Unknown tier: " + code);
        }
        return tier;
    }
}
