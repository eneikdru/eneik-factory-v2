package com.example.registry;

import java.util.Objects;

/**
 * A single ontology entity, identified only by its code and bound to a slot.
 * Real names are never stored here.
 */
public final class EntityRecord {

    private final String code;
    private final String slot;

    public EntityRecord(String code, String slot) {
        this.code = Objects.requireNonNull(code, "code");
        this.slot = Objects.requireNonNull(slot, "slot");
    }

    public String getCode() {
        return code;
    }

    public String getSlot() {
        return slot;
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
        return code.equals(other.code) && slot.equals(other.slot);
    }

    @Override
    public int hashCode() {
        return Objects.hash(code, slot);
    }

    @Override
    public String toString() {
        return "EntityRecord{" + code + " -> " + slot + "}";
    }
}
