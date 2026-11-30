package com.eneik.registry.weight;

/**
 * The three weight tiers. The tier codes are the only stable identifiers used in configuration and
 * error messages; the numeric weights live exclusively in {@link TierWeightTable}.
 */
public enum WeightTier {
    T1,
    T2,
    T3;

    public String code() {
        return name();
    }

    /**
     * Resolves a tier code, throwing a deterministic error for anything unknown.
     */
    public static WeightTier fromCode(String code) {
        if (code == null) {
            throw new WeightModelException("tier code must not be null");
        }
        for (WeightTier tier : values()) {
            if (tier.name().equals(code)) {
                return tier;
            }
        }
        throw new WeightModelException("unknown tier code " + code);
    }
}
