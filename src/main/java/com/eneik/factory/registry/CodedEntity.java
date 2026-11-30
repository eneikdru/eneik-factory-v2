package com.eneik.factory.registry;

import java.util.Objects;

/**
 * A coded ontology entity. Carries only coded identifiers and weights; it has no
 * field that could hold a real or personal name (rigid designator, BARCAN-TAG-02).
 */
public final class CodedEntity {

    private final String entityId;
    private final String slotId;
    private final Tier tier;
    private final double baseWeight;
    private final double effectiveWeight;

    public CodedEntity(String entityId, String slotId, Tier tier, double baseWeight, double effectiveWeight) {
        this.entityId = Objects.requireNonNull(entityId, "entityId");
        this.slotId = Objects.requireNonNull(slotId, "slotId");
        this.tier = Objects.requireNonNull(tier, "tier");
        this.baseWeight = baseWeight;
        this.effectiveWeight = effectiveWeight;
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

    public double effectiveWeight() {
        return effectiveWeight;
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof CodedEntity)) {
            return false;
        }
        CodedEntity that = (CodedEntity) other;
        return Double.compare(baseWeight, that.baseWeight) == 0
                && Double.compare(effectiveWeight, that.effectiveWeight) == 0
                && entityId.equals(that.entityId)
                && slotId.equals(that.slotId)
                && tier == that.tier;
    }

    @Override
    public int hashCode() {
        return Objects.hash(entityId, slotId, tier, baseWeight, effectiveWeight);
    }

    @Override
    public String toString() {
        return "CodedEntity{" + entityId + ", slot=" + slotId + ", tier=" + tier
                + ", base=" + baseWeight + ", effective=" + effectiveWeight + '}';
    }
}
