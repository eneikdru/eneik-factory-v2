package com.eneik.factory.orchestration;

/**
 * The single, canonical effective_weight function for the whole codebase.
 *
 * <p>Three-tier weighting: T3 (modern) base 5.0 with ceiling 8.0, T2 (transitional)
 * base 2.5 with ceiling 4.0, T1 (classical floor) base 1.0 with hard ceiling 1.5.
 * T3 has decisive priority over T2, which has decisive priority over T1.
 *
 * <p>No other module may re-implement this arithmetic. Callers that need ordering
 * must call {@link #of(Tier, double)} and compare the returned value.
 */
public final class EffectiveWeight {

    public enum Tier {
        T1(1.0d, 1.5d),
        T2(2.5d, 4.0d),
        T3(5.0d, 8.0d);

        private final double base;
        private final double ceiling;

        Tier(double base, double ceiling) {
            this.base = base;
            this.ceiling = ceiling;
        }

        public double base() {
            return base;
        }

        public double ceiling() {
            return ceiling;
        }
    }

    private EffectiveWeight() {
    }

    /**
     * Computes the effective weight for a tier and a raw (pre-clamp) weight.
     *
     * @param tier      the tier of the entity; must not be null
     * @param rawWeight the raw weight; must be finite and non-negative
     * @return the clamped effective weight, always within [tier.base, tier.ceiling]
     */
    public static double of(Tier tier, double rawWeight) {
        if (tier == null) {
            throw new IllegalArgumentException("tier must not be null");
        }
        if (!Double.isFinite(rawWeight) || rawWeight < 0.0d) {
            throw new IllegalArgumentException("rawWeight must be finite and non-negative: " + rawWeight);
        }
        double clamped = Math.max(tier.base(), Math.min(tier.ceiling(), rawWeight));
        // Normalise -0.0 to 0.0 so equality comparisons are stable.
        return clamped == 0.0d ? 0.0d : clamped;
    }
}
