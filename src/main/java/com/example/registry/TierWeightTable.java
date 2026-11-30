package com.example.registry;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Single source of truth for tier weight metadata.
 *
 * <p>This is the ONLY place in the codebase where the numeric tier constants
 * (T1/T2/T3 base and maximum weights) are allowed to appear. Every other
 * component must read them from an instance of this class.
 */
public final class TierWeightTable {

    public static final String TIER_T1 = "T1";
    public static final String TIER_T2 = "T2";
    public static final String TIER_T3 = "T3";

    private final Map<String, TierWeight> tiers;

    private TierWeightTable(Map<String, TierWeight> tiers) {
        this.tiers = Collections.unmodifiableMap(new LinkedHashMap<>(tiers));
    }

    /**
     * The canonical tier table. T3 outranks T2 outranks T1 by construction.
     */
    public static TierWeightTable canonical() {
        Map<String, TierWeight> tiers = new LinkedHashMap<>();
        tiers.put(TIER_T1, new TierWeight(TIER_T1, 1.0d, 1.5d));
        tiers.put(TIER_T2, new TierWeight(TIER_T2, 2.5d, 4.0d));
        tiers.put(TIER_T3, new TierWeight(TIER_T3, 5.0d, 8.0d));
        return new TierWeightTable(tiers);
    }

    /**
     * Builds a tier table from supplied values and validates it against the
     * canonical ordering. A configuration that contradicts the canonical
     * values fails validation immediately.
     *
     * @throws IllegalStateException when the supplied configuration contradicts
     *     the canonical tier table
     */
    public static TierWeightTable validated(Map<String, TierWeight> supplied) {
        Objects.requireNonNull(supplied, "supplied tier table must not be null");
        TierWeightTable canonical = canonical();
        for (Map.Entry<String, TierWeight> entry : canonical.tiers.entrySet()) {
            TierWeight actual = supplied.get(entry.getKey());
            if (actual == null) {
                throw new IllegalStateException(
                        "tier configuration missing required tier " + entry.getKey());
            }
            TierWeight expected = entry.getValue();
            if (Double.compare(actual.baseWeight(), expected.baseWeight()) != 0
                    || Double.compare(actual.maxWeight(), expected.maxWeight()) != 0) {
                throw new IllegalStateException(
                        "tier configuration contradicts canonical values for tier "
                                + entry.getKey());
            }
        }
        if (supplied.size() != canonical.tiers.size()) {
            throw new IllegalStateException("tier configuration contains unknown tiers");
        }
        return canonical;
    }

    public TierWeight require(String tier) {
        TierWeight weight = tiers.get(tier);
        if (weight == null) {
            throw new IllegalArgumentException("unknown tier: " + tier);
        }
        return weight;
    }

    public boolean contains(String tier) {
        return tiers.containsKey(tier);
    }

    public Map<String, TierWeight> asMap() {
        return tiers;
    }

    /**
     * Test-only factory that bypasses canonical validation. Package-private so
     * it is not part of the public surface.
     */
    static TierWeightTable unvalidatedForTest(Map<String, TierWeight> tiers) {
        return new TierWeightTable(tiers);
    }
}
