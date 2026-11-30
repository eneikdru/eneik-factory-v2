package com.example.registry;

import java.util.Objects;

/**
 * One ontology entity, identified by code only.
 *
 * <p>No real name is ever stored here: the record is the persisted, code-only
 * projection of a catalogue entry (Frege: the reference is the code, the sense
 * stays in the catalogue file).
 */
public final class EntityRecord {

    private final String code;
    private final String slot;
    private final double baseWeight;
    private final double maxWeight;

    public EntityRecord(String code, String slot, double baseWeight, double maxWeight) {
        this.code = Objects.requireNonNull(code, "code");
        this.slot = Objects.requireNonNull(slot, "slot");
        this.baseWeight = baseWeight;
        this.maxWeight = maxWeight;
    }

    public String getCode() {
        return code;
    }

    public String getSlot() {
        return slot;
    }

    public double getBaseWeight() {
        return baseWeight;
    }

    public double getMaxWeight() {
        return maxWeight;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof EntityRecord)) {
            return false;
        }
        EntityRecord other = (EntityRecord) o;
        return code.equals(other.code)
                && slot.equals(other.slot)
                && Double.compare(baseWeight, other.baseWeight) == 0
                && Double.compare(maxWeight, other.maxWeight) == 0;
    }

    @Override
    public int hashCode() {
        return Objects.hash(code, slot, baseWeight, maxWeight);
    }

    @Override
    public String toString() {
        return "EntityRecord{code=" + code + ", slot=" + slot
                + ", baseWeight=" + baseWeight + ", maxWeight=" + maxWeight + '}';
    }
}
