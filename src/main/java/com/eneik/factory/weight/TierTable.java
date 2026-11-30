package com.eneik.factory.weight;

import java.util.Objects;

/**
 * Read-only accessor for tier base weights and hard ceilings.
 *
 * <p>Kept as a separate seam so the resolver does not depend on the enum directly and
 * tests can substitute a fixed table without touching production constants.
 */
public final class TierTable {

    public static final TierTable DEFAULT = new TierTable();

    public double baseWeight(Tier tier) {
        return Objects.requireNonNull(tier, "tier").baseWeight();
    }

    public double maxWeight(Tier tier) {
        return Objects.requireNonNull(tier, "tier").maxWeight();
    }
}
