package com.eneik.registry;

import java.util.Objects;

/**
 * Immutable coded entity descriptor.
 *
 * <p>Rigid designator: the {@code entityId} (e.g. {@code ENT-042}) is the only
 * referent. There is deliberately no field for a personal or real name — the
 * type system itself makes a name leak impossible on this path.
 */
public final class CodedEntity {

    private final String entityId;
    private final String slotId;
    private final Tier tier;
    private final double baseWeight;
    private final double weightCeiling;

    public CodedEntity(String entityId, String slotId, Tier tier, double baseWeight, double weightCeiling) {
        this.entityId = Objects.requireNonNull(entityId, "entityId");
        this.slotId = Objects.requireNonNull(slotId, "slotId");
        this.tier = Objects.requireNonNull(tier, "tier");
        this.baseWeight = baseWeight;
        this.weightCeiling = weightCeiling;
    }

    public String entityId() {
        return entityId;
    }

    public String slotId() {
        return slotId;
    }

    public Tier tier() {
        return tier;
    }

    public double baseWeight() {
        return baseWeight;
    }

    public double weightCeiling() {
        return weightCeiling;
    }

    /**
     * Effective weight used by downstream ranking. Kept as a single derived
     * value so callers never re-implement the tier arithmetic.
     */
    public double effectiveWeight() {
        return Math.min(baseWeight, weightCeiling);
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof CodedEntity)) {
            return false;
        }
        CodedEntity other = (CodedEntity) o;
        return Double.compare(baseWeight, other.baseWeight) == 0
                && Double.compare(weightCeiling, other.weightCeiling) == 0
                && entityId.equals(other.entityId)
                && slotId.equals(other.slotId)
                && tier == other.tier;
    }

    @Override
    public int hashCode() {
        return Objects.hash(entityId, slotId, tier, baseWeight, weightCeiling);
    }

    @Override
    public String toString() {
        return "CodedEntity{" + entityId + ", " + slotId + ", " + tier
                + ", base=" + baseWeight + ", ceiling=" + weightCeiling + '}';
    }
}
