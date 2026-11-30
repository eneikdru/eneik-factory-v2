package com.example.registry.weight;

import jakarta.annotation.PostConstruct;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * Single source of truth for tier weights.
 *
 * <p>The tier table is a stored fact: T3 outranks T2 outranks T1. The numeric
 * constants below are the only place in the codebase where those values are
 * allowed to appear. Any other component that needs a tier weight must read it
 * from this bean.
 *
 * <p>Validation runs at startup ({@link PostConstruct}) and fails fast with a
 * deterministic error naming only the offending tier code, so a misconfigured
 * deployment cannot silently start with a broken ordering.
 */
@Component
@ConfigurationProperties(prefix = "registry.weight")
public class TierWeightProperties {

    /** Canonical tier codes, ordered from highest to lowest authority. */
    public static final String TIER_T3 = "T3";
    public static final String TIER_T2 = "T2";
    public static final String TIER_T1 = "T1";

    /** Canonical base weights, keyed by tier code. */
    private static final Map<String, Double> CANONICAL_BASE;

    /** Canonical maximum weights, keyed by tier code. */
    private static final Map<String, Double> CANONICAL_MAX;

    static {
        Map<String, Double> base = new LinkedHashMap<>();
        base.put(TIER_T3, 5.0d);
        base.put(TIER_T2, 2.5d);
        base.put(TIER_T1, 1.0d);
        CANONICAL_BASE = Collections.unmodifiableMap(base);

        Map<String, Double> max = new LinkedHashMap<>();
        max.put(TIER_T3, 8.0d);
        max.put(TIER_T2, 4.0d);
        max.put(TIER_T1, 1.5d);
        CANONICAL_MAX = Collections.unmodifiableMap(max);
    }

    /** Configured tiers, keyed by tier code. Populated from application properties. */
    private Map<String, TierWeight> tiers = new LinkedHashMap<>();

    public Map<String, TierWeight> getTiers() {
        return tiers;
    }

    public void setTiers(Map<String, TierWeight> tiers) {
        this.tiers = tiers == null ? new LinkedHashMap<>() : tiers;
    }

    /**
     * Validates the configured tier table against the canonical values.
     *
     * <p>Fails with an {@link IllegalStateException} whose message names only
     * the offending tier code (never the whole configuration), so operators can
     * locate the problem without leaking unrelated settings into logs.
     */
    @PostConstruct
    public void validate() {
        if (tiers == null || tiers.isEmpty()) {
            // No explicit configuration: fall back to the canonical table.
            Map<String, TierWeight> defaults = new LinkedHashMap<>();
            for (String code : CANONICAL_BASE.keySet()) {
                defaults.put(code, new TierWeight(CANONICAL_BASE.get(code), CANONICAL_MAX.get(code)));
            }
            this.tiers = defaults;
            return;
        }

        for (Map.Entry<String, TierWeight> entry : tiers.entrySet()) {
            String code = entry.getKey();
            TierWeight weight = entry.getValue();

            if (!CANONICAL_BASE.containsKey(code)) {
                throw new IllegalStateException("Unknown tier code: " + code);
            }
            if (weight == null) {
                throw new IllegalStateException("Missing weight for tier: " + code);
            }
            double base = weight.getBaseWeight();
            double max = weight.getMaxWeight();

            if (Double.compare(base, CANONICAL_BASE.get(code)) != 0) {
                throw new IllegalStateException("Base weight mismatch for tier: " + code);
            }
            if (Double.compare(max, CANONICAL_MAX.get(code)) != 0) {
                throw new IllegalStateException("Max weight mismatch for tier: " + code);
            }
            if (base > max) {
                throw new IllegalStateException("Base weight exceeds max for tier: " + code);
            }
        }

        for (String code : CANONICAL_BASE.keySet()) {
            if (!tiers.containsKey(code)) {
                throw new IllegalStateException("Missing tier: " + code);
            }
        }
    }

    /**
     * Resolves the effective weight for a tier under a runtime multiplier.
     *
     * <p>effective_weight = min(max_weight, base_weight * runtime_multiplier).
     * The hard ceiling is enforced here, so T1 can never exceed 1.5 regardless
     * of the multiplier supplied by callers.
     */
    public double effectiveWeight(String tierCode, double runtimeMultiplier) {
        TierWeight weight = tiers.get(tierCode);
        if (weight == null) {
            throw new IllegalArgumentException("Unknown tier code: " + tierCode);
        }
        if (runtimeMultiplier < 0.0d) {
            throw new IllegalArgumentException("Negative runtime multiplier for tier: " + tierCode);
        }
        return Math.min(weight.getMaxWeight(), weight.getBaseWeight() * runtimeMultiplier);
    }

    /** Immutable base/max pair for a single tier. */
    public static final class TierWeight {
        private double baseWeight;
        private double maxWeight;

        public TierWeight() {
        }

        public TierWeight(double baseWeight, double maxWeight) {
            this.baseWeight = baseWeight;
            this.maxWeight = maxWeight;
        }

        public double getBaseWeight() {
            return baseWeight;
        }

        public void setBaseWeight(double baseWeight) {
            this.baseWeight = baseWeight;
        }

        public double getMaxWeight() {
            return maxWeight;
        }

        public void setMaxWeight(double maxWeight) {
            this.maxWeight = maxWeight;
        }
    }
}
