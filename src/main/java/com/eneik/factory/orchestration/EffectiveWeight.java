package com.eneik.factory.orchestration;

/**
 * The single, shared effective_weight function for the whole codebase.
 *
 * <p>No second formula may exist. Every consumer that needs to rank work items or
 * memory slots (Memorilla K=16) must call {@link #of(Tier, double)} or
 * {@link #compare(double, double)} rather than re-deriving a weight.
 *
 * <p>Tiers (rigid designation, one meaning per identifier):
 * <ul>
 *   <li>T3 - modern entities, base 5.0, ceiling 8.0, decisive priority</li>
 *   <li>T2 - transitional layer, base 2.5, ceiling 4.0</li>
 *   <li>T1 - classical floor, base 1.0, hard ceiling 1.5</li>
 * </ul>
 */
public final class EffectiveWeight {

    /** Weight tier of an entity or candidate work item. */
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
     * Computes the effective weight of a candidate.
     *
     * @param tier  the tier of the candidate, never {@code null}
     * @param boost a non-negative boost applied on top of the tier base
     * @return the tier base plus boost, clamped to the tier ceiling
     * @throws IllegalArgumentException if {@code tier} is null or {@code boost} is negative or not finite
     */
    public static double of(Tier tier, double boost) {
        if (tier == null) {
            throw new IllegalArgumentException("tier must not be null");
        }
        if (Double.isNaN(boost) || Double.isInfinite(boost) || boost < 0.0d) {
            throw new IllegalArgumentException("boost must be finite and non-negative, was " + boost);
        }
        double raw = tier.base() + boost;
        return Math.min(raw, tier.ceiling());
    }

    /**
     * Total ordering used by candidate selection: higher effective weight first.
     *
     * @return negative if {@code left} should be selected before {@code right}
     */
    public static int compare(double left, double right) {
        return Double.compare(right, left);
    }
}
