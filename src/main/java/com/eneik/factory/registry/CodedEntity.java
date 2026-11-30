package com.eneik.factory.registry;

import java.util.Objects;

/**
 * Immutable coded entity record.
 *
 * <p>Rigid designator (BARCAN-TAG-02): the {@code id} field fixes the referent
 * across every module and environment. This type intentionally carries no
 * personal or real-name field, so downstream weighting and ranking code has no
 * path to a real name.
 */
public final class CodedEntity {

    private final String id;
    private final String slot;
    private final Tier tier;
    private final double weight;

    public CodedEntity(String id, String slot, Tier tier, double weight) {
        this.id = Objects.requireNonNull(id, "id");
        this.slot = Objects.requireNonNull(slot, "slot");
        this.tier = Objects.requireNonNull(tier, "tier");
        this.weight = weight;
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

    public double weight() {
        return weight;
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
        return Double.compare(weight, that.weight) == 0
                && id.equals(that.id)
                && slot.equals(that.slot)
                && tier == that.tier;
    }

    @Override
    public int hashCode() {
        return Objects.hash(id, slot, tier, weight);
    }

    @Override
    public String toString() {
        return "CodedEntity{id=" + id + ", slot=" + slot + ", tier=" + tier + ", weight=" + weight + '}';
    }
}
