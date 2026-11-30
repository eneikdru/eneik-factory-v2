package com.eneik.factory.orchestration;

/**
 * The single, canonical effective-weight function of the system.
 *
 * <p>Tier ceilings are hard: a T3 entity can never be outweighed by any number of T1/T2
 * entities, because the ceiling is applied to the tier base weight before any bonus.
 * No other class in this codebase may compute a weight; all ranking and selection
 * must call {@link #of(Tier, double)}.
 */
public final class EffectiveWeight {

    /** Base weight of the modern tier. */
    public static final double T3_BASE = 5.0;
    /** Hard ceiling of the modern tier. */
    public static final double T3_CEILING = 8.0;
    /** Base weight of the transitional tier. */
    public static final double T2_BASE = 2.5;
    /** Hard ceiling of the transitional tier. */
    public static final double T2_CEILING = 4.0;
    /** Base weight of the classical floor tier. */
    public static final double T1_BASE = 1.0;
    /** Hard ceiling of the classical floor tier. */
    public static final double T1_CEILING = 1.5;

    private EffectiveWeight() {
    }

    /**
     * Computes the effective weight of an entity.
     *
     * @param tier  the weight tier of the entity, never {@code null}
     * @param bonus a non-negative calibration bonus added to the tier base weight
     * @return the effective weight, clamped to the tier ceiling
     * @throws IllegalArgumentException if {@code tier} is null or {@code bonus} is negative or not finite
     */
    public static double of(Tier tier, double bonus) {
        if (tier == null) {
            throw new IllegalArgumentException("tier must not be null");
        }
        if (Double.isNaN(bonus) || Double.isInfinite(bonus) || bonus < 0.0) {
            throw new IllegalArgumentException("bonus must be a finite non-negative value, got " + bonus);
        }
        double raw = tier.base() + bonus;
        return Math.min(raw, tier.ceiling());
    }

    /** Weight tiers, ordered from the classical floor to the modern decisive tier. */
    public enum Tier {
        T1(T1_BASE, T1_CEILING),
        T2(T2_BASE, T2_CEILING),
        T3(T3_BASE, T3_CEILING);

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
}
