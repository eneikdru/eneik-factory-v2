package com.eneik.production.registry;

import java.util.Collections;
import java.util.EnumMap;
import java.util.Map;

/**
 * The single source of truth for tier weights.
 *
 * <p>Every numeric tier constant in the codebase lives here and nowhere else. Any other
 * component that needs a tier's base or maximum weight must read it from this table.
 *
 * <p>Invariants enforced at construction time:
 * <ul>
 *   <li>T3 base = 5.0, max = 8.0</li>
 *   <li>T2 base = 2.5, max = 4.0</li>
 *   <li>T1 base = 1.0, max = 1.5 (hard ceiling)</li>
 *   <li>base weight of every tier is greater than zero and not above its own maximum</li>
 *   <li>base weights are strictly ordered T3 &gt; T2 &gt; T1</li>
 * </ul>
 */
public final class TierWeightTable {

    private static final Map<Tier, TierWeight> CANONICAL;

    static {
        Map<Tier, TierWeight> canonical = new EnumMap<>(Tier.class);
        canonical.put(Tier.T3, new TierWeight(Tier.T3, 5.0d, 8.0d));
        canonical.put(Tier.T2, new TierWeight(Tier.T2, 2.5d, 4.0d));
        canonical.put(Tier.T1, new TierWeight(Tier.T1, 1.0d, 1.5d));
        CANONICAL = Collections.unmodifiableMap(canonical);
    }

    private final Map<Tier, TierWeight> weights;

    private TierWeightTable(Map<Tier, TierWeight> weights) {
        this.weights = weights;
    }

    /**
     * Returns the canonical tier table. This is the only place the numeric tier constants exist.
     */
    public static TierWeightTable canonical() {
        return new TierWeightTable(CANONICAL);
    }

    /**
     * Builds a tier table from supplied values and validates it against the canonical invariants.
     *
     * @throws TierConfigurationException if the supplied configuration contradicts the invariants
     */
    public static TierWeightTable of(Map<Tier, TierWeight> supplied) {
        if (supplied == null) {
            throw new TierConfigurationException("tier configuration must not be null");
        }
        Map<Tier, TierWeight> copy = new EnumMap<>(Tier.class);
        for (Tier tier : Tier.values()) {
            TierWeight weight = supplied.get(tier);
            if (weight == null) {
                throw new TierConfigurationException("missing configuration for tier " + tier.name());
            }
            if (weight.tier() != tier) {
                throw new TierConfigurationException(
                        "tier configuration mismatch: key " + tier.name() + " carries " + weight.tier().name());
            }
            copy.put(tier, weight);
        }
        TierWeightTable table = new TierWeightTable(Collections.unmodifiableMap(copy));
        table.validate();
        return table;
    }

    /**
     * Validates this table against the canonical invariants. Called at startup.
     *
     * @throws TierConfigurationException if any invariant is violated
     */
    public void validate() {
        for (Tier tier : Tier.values()) {
            TierWeight weight = weights.get(tier);
            if (weight == null) {
                throw new TierConfigurationException("missing configuration for tier " + tier.name());
            }
            if (weight.baseWeight() <= 0.0d) {
                throw new TierConfigurationException(
                        "tier " + tier.name() + " base weight must be positive");
            }
            if (weight.baseWeight() > weight.maxWeight()) {
                throw new TierConfigurationException(
                        "tier " + tier.name() + " base weight exceeds its own maximum");
            }
        }
        TierWeight t3 = weights.get(Tier.T3);
        TierWeight t2 = weights.get(Tier.T2);
        TierWeight t1 = weights.get(Tier.T1);
        if (!(t3.baseWeight() > t2.baseWeight() && t2.baseWeight() > t1.baseWeight())) {
            throw new TierConfigurationException("tier base weights must be strictly ordered T3 > T2 > T1");
        }
        if (!(t3.maxWeight() > t2.maxWeight() && t2.maxWeight() > t1.maxWeight())) {
            throw new TierConfigurationException("tier maximum weights must be strictly ordered T3 > T2 > T1");
        }
    }

    public TierWeight require(Tier tier) {
        TierWeight weight = weights.get(tier);
        if (weight == null) {
            throw new TierConfigurationException("missing configuration for tier " + tier.name());
        }
        return weight;
    }

    public double baseWeight(Tier tier) {
        return require(tier).baseWeight();
    }

    public double maxWeight(Tier tier) {
        return require(tier).maxWeight();
    }

    /**
     * Computes the effective weight for a tier: {@code min(max_weight, base_weight * runtime_multiplier)}.
     * The maximum weight is a hard ceiling and is never exceeded, regardless of the multiplier.
     */
    public double effectiveWeight(Tier tier, double runtimeMultiplier) {
        if (Double.isNaN(runtimeMultiplier) || runtimeMultiplier < 0.0d) {
            throw new TierConfigurationException("runtime multiplier must be a non-negative number");
        }
        TierWeight weight = require(tier);
        return Math.min(weight.maxWeight(), weight.baseWeight() * runtimeMultiplier);
    }
}
