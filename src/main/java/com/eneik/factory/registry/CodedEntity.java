package com.eneik.factory.registry;

import java.util.Objects;

/**
 * Immutable registry record for a single coded entity.
 *
 * <p>This type is the rigid referent for a coded entity id: it carries only coded
 * fields (id, slot, tier, weights). It deliberately has no field for a personal or
 * real name, so no downstream consumer can obtain one through this path.
 */
public final class CodedEntity {

    private final String id;
    private final String slot;
    private final Tier tier;
    private final double baseWeight;
    private final double weightCeiling;

    public CodedEntity(String id, String slot, Tier tier, double baseWeight, double weightCeiling) {
        this.id = Objects.requireNonNull(id, "id");
        this.slot = Objects.requireNonNull(slot, "slot");
        this.tier = Objects.requireNonNull(tier, "tier");
        this.baseWeight = baseWeight;
        this.weightCeiling = weightCeiling;
    }

    public String id() {
        return id;
    }

    public String slot() {
        return slot;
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
                && Double.compare(weightCeiling, that.weightCeiling) == 0
                && id.equals(that.id)
                && slot.equals(that.slot)
                && tier == that.tier;
    }

    @Override
    public int hashCode() {
        return Objects.hash(id, slot, tier, baseWeight, weightCeiling);
    }

    @Override
    public String toString() {
        return "CodedEntity{id=" + id + ", slot=" + slot + ", tier=" + tier
                + ", baseWeight=" + baseWeight + ", weightCeiling=" + weightCeiling + '}';
    }
}
