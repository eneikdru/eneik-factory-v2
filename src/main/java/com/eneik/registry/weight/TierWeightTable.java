package com.eneik.registry.weight;

import java.util.Collections;
import java.util.EnumMap;
import java.util.Map;

/**
 * The single source of truth for tier base and maximum weights.
 *
 * <p>Every other place in the codebase that needs a tier's base weight or maximum weight must read it
 * from an instance of this class. The numeric constants appear here and nowhere else.
 *
 * <p>T3 (base 5.0, max 8.0) outranks T2 (base 2.5, max 4.0) outranks T1 (base 1.0, max 1.5).
 */
public final class TierWeightTable {

    /** Canonical, immutable tier table. */
    public static final TierWeightTable CANONICAL = new TierWeightTable(
            Map.of(
                    WeightTier.T1, new TierWeight(WeightTier.T1, 1.0d, 1.5d),
                    WeightTier.T2, new TierWeight(WeightTier.T2, 2.5d, 4.0d),
                    WeightTier.T3, new TierWeight(WeightTier.T3, 5.0d, 8.0d)));

    private final Map<WeightTier, TierWeight> weights;

    public TierWeightTable(Map<WeightTier, TierWeight> weights) {
        if (weights == null) {
            throw new WeightModelException("tier table must not be null");
        }
        EnumMap<WeightTier, TierWeight> copy = new EnumMap<>(WeightTier.class);
        for (WeightTier tier : WeightTier.values()) {
            TierWeight entry = weights.get(tier);
            if (entry == null) {
                throw new WeightModelException("tier table is missing an entry for " + tier.code());
            }
            if (entry.tier() != tier) {
                throw new WeightModelException(
                        "tier table entry for " + tier.code() + " declares tier " + entry.tier().code());
            }
            if (entry.baseWeight() <= 0.0d) {
                throw new WeightModelException(
                        "tier " + tier.code() + " has non-positive base weight " + entry.baseWeight());
            }
            if (entry.maxWeight() < entry.baseWeight()) {
                throw new WeightModelException("tier " + tier.code() + " has max weight " + entry.maxWeight()
                        + " below its base weight " + entry.baseWeight());
            }
            copy.put(tier, entry);
        }
        this.weights = Collections.unmodifiableMap(copy);
    }

    /** Returns the entry for {@code tier}, never {@code null}. */
    public TierWeight require(WeightTier tier) {
        TierWeight entry = weights.get(tier);
        if (entry == null) {
            throw new WeightModelException("tier table is missing an entry for " + tier.code());
        }
        return entry;
    }

    public double baseWeight(WeightTier tier) {
        return require(tier).baseWeight();
    }

    public double maxWeight(WeightTier tier) {
        return require(tier).maxWeight();
    }

    public Map<WeightTier, TierWeight> asMap() {
        return weights;
    }
}
