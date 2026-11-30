package com.eneik.factory.weight;

import java.util.EnumMap;
import java.util.Map;
import java.util.Objects;

/**
 * Fixed tier weight table: T3 (base=5.0, max=8.0) &gt; T2 (base=2.5, max=4.0) &gt; T1 (base=1.0, max=1.5).
 *
 * <p>The T1 max of 1.5 is a hard ceiling: it is the cap applied after the product, so no runtime
 * multiplier can lift a T1 entity above it.
 */
public final class TierTable {

    private record Bounds(double base, double max) {}

    private final Map<Tier, Bounds> bounds;

    public TierTable() {
        Map<Tier, Bounds> map = new EnumMap<>(Tier.class);
        map.put(Tier.T3, new Bounds(5.0d, 8.0d));
        map.put(Tier.T2, new Bounds(2.5d, 4.0d));
        map.put(Tier.T1, new Bounds(1.0d, 1.5d));
        this.bounds = map;
    }

    public double baseWeight(Tier tier) {
        return boundsFor(tier).base();
    }

    public double maxWeight(Tier tier) {
        return boundsFor(tier).max();
    }

    private Bounds boundsFor(Tier tier) {
        Bounds b = bounds.get(Objects.requireNonNull(tier, "tier"));
        if (b == null) {
            throw new IllegalArgumentException("Unknown tier: " + tier);
        }
        return b;
    }
}
