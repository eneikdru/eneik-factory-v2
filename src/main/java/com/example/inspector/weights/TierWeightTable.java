package com.example.inspector.weights;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * The single tier table: T3 &gt;&gt; T2 &gt;&gt; T1 with their base and maximum weights.
 *
 * <p>Construction validates the whole table at once so a contradicting configuration fails
 * deterministically at startup instead of surfacing later as a silent ranking bug.
 */
public final class TierWeightTable {

    public static final String TIER_T1 = "T1";
    public static final String TIER_T2 = "T2";
    public static final String TIER_T3 = "T3";

    private static final Set<String> KNOWN_TIERS = Set.of(TIER_T1, TIER_T2, TIER_T3);

    private final Map<String, TierWeight> byTier;

    private TierWeightTable(Map<String, TierWeight> byTier) {
        this.byTier = Collections.unmodifiableMap(byTier);
    }

    /**
     * Builds and validates the tier table.
     *
     * @throws IllegalStateException when a tier is missing, unknown, has a non-positive base
     *     weight, or has a base weight above its own maximum
     */
    public static TierWeightTable of(Map<String, TierWeight> configured) {
        Objects.requireNonNull(configured, "configured");
        Map<String, TierWeight> ordered = new LinkedHashMap<>();
        for (String tier : KNOWN_TIERS) {
            TierWeight weight = configured.get(tier);
            if (weight == null) {
                throw new IllegalStateException("missing tier configuration: " + tier);
            }
            validate(tier, weight);
            ordered.put(tier, weight);
        }
        for (String tier : configured.keySet()) {
            if (!KNOWN_TIERS.contains(tier)) {
                throw new IllegalStateException("unknown tier configuration: " + tier);
            }
        }
        return new TierWeightTable(ordered);
    }

    private static void validate(String tier, TierWeight weight) {
        if (!Double.isFinite(weight.baseWeight()) || weight.baseWeight() <= 0.0) {
            throw new IllegalStateException(
                    "invalid base weight for tier " + tier + ": " + weight.baseWeight());
        }
        if (!Double.isFinite(weight.maxWeight()) || weight.maxWeight() <= 0.0) {
            throw new IllegalStateException(
                    "invalid max weight for tier " + tier + ": " + weight.maxWeight());
        }
        if (weight.baseWeight() > weight.maxWeight()) {
            throw new IllegalStateException(
                    "base weight exceeds max weight for tier " + tier);
        }
    }

    public TierWeight require(String tier) {
        TierWeight weight = byTier.get(tier);
        if (weight == null) {
            throw new IllegalStateException("unknown tier: " + tier);
        }
        return weight;
    }

    public Map<String, TierWeight> asMap() {
        return byTier;
    }
}
