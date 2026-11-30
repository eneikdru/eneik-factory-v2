package com.eneik.registry;

import java.util.Objects;

/** Immutable base/max weight pair for a single tier. */
public final class TierWeight {

    private final String tier;
    private final double baseWeight;
    private final double maxWeight;

    public TierWeight(String tier, double baseWeight, double maxWeight) {
        this.tier = Objects.requireNonNull(tier, "tier");
        if (Double.isNaN(baseWeight) || Double.isInfinite(baseWeight)) {
            throw new RegistryValidationException("tier " + tier + " has non-finite base weight");
        }
        if (Double.isNaN(maxWeight) || Double.isInfinite(maxWeight)) {
            throw new RegistryValidationException("tier " + tier + " has non-finite max weight");
        }
        if (baseWeight > maxWeight) {
            throw new RegistryValidationException(
                    "tier " + tier + " has base weight " + baseWeight
                            + " above its own maximum " + maxWeight);
        }
        this.baseWeight = baseWeight;
        this.maxWeight = maxWeight;
    }

    public String tier() {
        return tier;
    }

    public double baseWeight() {
        return baseWeight;
    }

    public double maxWeight() {
        return maxWeight;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof TierWeight)) {
            return false;
        }
        TierWeight other = (TierWeight) o;
        return tier.equals(other.tier)
                && Double.compare(baseWeight, other.baseWeight) == 0
                && Double.compare(maxWeight, other.maxWeight) == 0;
    }

    @Override
    public int hashCode() {
        return Objects.hash(tier, baseWeight, maxWeight);
    }

    @Override
    public String toString() {
        return "TierWeight{" + tier + ", base=" + baseWeight + ", max=" + maxWeight + '}';
    }
}
