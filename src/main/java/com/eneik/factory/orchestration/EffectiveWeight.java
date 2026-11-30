package com.eneik.factory.orchestration;

/**
 * The single shared effective_weight function.
 *
 * <p>Every candidate-selection path in the codebase must call this class.
 * A second formula anywhere else is a defect: it would let two orderings
 * disagree about the same candidate set.</p>
 *
 * <p>Tier ceilings are hard caps: T3 base 5.0 capped at 8.0, T2 base 2.5
 * capped at 4.0, T1 base 1.0 capped at 1.5.</p>
 */
public final class EffectiveWeight {

    public enum Tier {
        T1(1.0, 1.5),
        T2(2.5, 4.0),
        T3(5.0, 8.0);

        private final double base;
        private final double ceiling;

        Tier(double base, double ceiling) {
            this.base = base;
            this.ceiling = ceiling;
        }

        public double getBase() {
            return base;
        }

        public double getCeiling() {
            return ceiling;
        }
    }

    private EffectiveWeight() {
    }

    /**
     * Computes the effective weight of a candidate.
     *
     * @param tier          the entity tier
     * @param qualityFactor non-negative multiplier applied to the tier base
     * @return the effective weight, never above the tier ceiling
     */
    public static double of(Tier tier, double qualityFactor) {
        if (qualityFactor < 0.0) {
            throw new IllegalArgumentException("qualityFactor must be >= 0");
        }
        double raw = tier.getBase() * qualityFactor;
        return Math.min(raw, tier.getCeiling());
    }
}
