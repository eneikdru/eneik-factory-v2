package com.eneik.production.registry;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The single source of truth for tier weights.
 *
 * <p>Every numeric tier constant in the codebase lives here and nowhere else.
 * T3 outranks T2 outranks T1 because the stored base/max weights say so, not
 * because some caller assumes it.
 */
public final class TierWeightTable {

    public static final String TIER_T3 = "T3";
    public static final String TIER_T2 = "T2";
    public static final String TIER_T1 = "T1";

    private static final Map<String, TierWeight> CANONICAL;

    static {
        Map<String, TierWeight> tiers = new LinkedHashMap<>();
        tiers.put(TIER_T3, new TierWeight(TIER_T3, 5.0, 8.0));
        tiers.put(TIER_T2, new TierWeight(TIER_T2, 2.5, 4.0));
        tiers.put(TIER_T1, new TierWeight(TIER_T1, 1.0, 1.5));
        CANONICAL = Collections.unmodifiableMap(tiers);
    }

    private TierWeightTable() {
    }

    /** Returns the canonical, immutable tier table. */
    public static Map<String, TierWeight> canonical() {
        return CANONICAL;
    }

    /**
     * Validates a supplied tier table against the canonical one.
     *
     * @throws WeightModelException if the supplied table contradicts the canonical values
     */
    public static void validateAgainstCanonical(Map<String, TierWeight> supplied) {
        if (supplied == null) {
            throw new WeightModelException("tier table is missing");
        }
        for (Map.Entry<String, TierWeight> entry : CANONICAL.entrySet()) {
            TierWeight actual = supplied.get(entry.getKey());
            if (actual == null) {
                throw new WeightModelException("tier table is missing tier " + entry.getKey());
            }
            TierWeight expected = entry.getValue();
            if (Double.compare(expected.baseWeight(), actual.baseWeight()) != 0
                    || Double.compare(expected.maxWeight(), actual.maxWeight()) != 0) {
                throw new WeightModelException("tier table contradicts canonical values for tier "
                        + entry.getKey());
            }
        }
        for (String tier : supplied.keySet()) {
            if (!CANONICAL.containsKey(tier)) {
                throw new WeightModelException("tier table declares unknown tier " + tier);
            }
        }
    }
}
