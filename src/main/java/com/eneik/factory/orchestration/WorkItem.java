package com.eneik.factory.orchestration;

import java.util.Objects;

/**
 * A candidate work item that the engine may select next.
 *
 * <p>Carries the tier used by {@link WeightPolicy#effectiveWeight} to rank
 * candidates. The tier is a rigid designator: T1, T2, T3 map to fixed base
 * weights and ceilings defined once in {@link WeightPolicy}.
 */
public final class WorkItem {

    public enum Tier {
        T1,
        T2,
        T3
    }

    private final String id;
    private final Tier tier;
    private final double rawWeight;

    public WorkItem(String id, Tier tier, double rawWeight) {
        if (id == null || id.isEmpty()) {
            throw new IllegalArgumentException("work item id must not be empty");
        }
        if (tier == null) {
            throw new IllegalArgumentException("tier must not be null");
        }
        this.id = id;
        this.tier = tier;
        this.rawWeight = rawWeight;
    }

    public String getId() {
        return id;
    }

    public Tier getTier() {
        return tier;
    }

    public double getRawWeight() {
        return rawWeight;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof WorkItem)) {
            return false;
        }
        WorkItem other = (WorkItem) o;
        return Objects.equals(id, other.id);
    }

    @Override
    public int hashCode() {
        return Objects.hash(id);
    }

    @Override
    public String toString() {
        return "WorkItem{" + id + ", tier=" + tier + ", rawWeight=" + rawWeight + "}";
    }
}
