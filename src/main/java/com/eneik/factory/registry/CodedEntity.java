package com.eneik.factory.registry;

import java.util.Objects;

/**
 * Immutable coded entity descriptor.
 *
 * <p>Rigid designation (BARCAN-TAG-02): the only identity of an entity is its coded id
 * ({@code ENT-0NN}) plus its slot ({@code SLOT-0N}). There is deliberately no field for a
 * personal or real name anywhere in this type, so no downstream consumer can obtain one.
 */
public final class CodedEntity {

    private final String entityId;
    private final String slotId;
    private final Tier tier;
    private final double baseWeight;
    private final double weightCeiling;

    public CodedEntity(String entityId, String slotId, Tier tier, double baseWeight, double weightCeiling) {
        this.entityId = requireNonBlank(entityId, "entityId");
        this.slotId = requireNonBlank(slotId, "slotId");
        this.tier = Objects.requireNonNull(tier, "tier");
        if (!Double.isFinite(baseWeight)) {
            throw new IllegalArgumentException("baseWeight must be finite");
        }
        if (!Double.isFinite(weightCeiling)) {
            throw new IllegalArgumentException("weightCeiling must be finite");
        }
        if (baseWeight > weightCeiling) {
            throw new IllegalArgumentException("baseWeight must not exceed weightCeiling");
        }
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

    private static String requireNonBlank(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " must not be blank");
        }
        return value;
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof CodedEntity that)) {
            return false;
        }
        return entityId.equals(that.entityId)
                && slotId.equals(that.slotId)
                && tier == that.tier
                && Double.compare(baseWeight, that.baseWeight) == 0
                && Double.compare(weightCeiling, that.weightCeiling) == 0;
    }

    @Override
    public int hashCode() {
        return Objects.hash(entityId, slotId, tier, baseWeight, weightCeiling);
    }

    @Override
    public String toString() {
        return "CodedEntity{" + entityId + ", " + slotId + ", " + tier + "}";
    }
}
