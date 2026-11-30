package com.eneik.factory.orchestration;

/**
 * The single, canonical effective-weight function for the whole codebase.
 *
 * <p>Three-tier weighting: T3 (base 5.0, ceiling 8.0) outranks T2 (base 2.5,
 * ceiling 4.0) which outranks T1 (base 1.0, hard ceiling 1.5). The effective
 * weight is the raw weight clamped to the tier's ceiling, floored at the
 * tier's base weight. No other module may define a second weighting formula.
 */
public final class WeightPolicy {

    private WeightPolicy() {
    }

    public static double baseWeight(WorkItem.Tier tier) {
        if (tier == WorkItem.Tier.T3) {
            return 5.0;
        }
        if (tier == WorkItem.Tier.T2) {
            return 2.5;
        }
        return 1.0;
    }

    public static double ceiling(WorkItem.Tier tier) {
        if (tier == WorkItem.Tier.T3) {
            return 8.0;
        }
        if (tier == WorkItem.Tier.T2) {
            return 4.0;
        }
        return 1.5;
    }

    /**
     * Canonical effective weight: raw weight clamped into the tier's
     * [base, ceiling] band.
     */
    public static double effectiveWeight(WorkItem item) {
        double base = baseWeight(item.getTier());
        double ceiling = ceiling(item.getTier());
        double raw = item.getRawWeight();
        if (raw < base) {
            return base;
        }
        if (raw > ceiling) {
            return ceiling;
        }
        return raw;
    }
}
