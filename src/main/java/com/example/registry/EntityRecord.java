package com.example.registry;

import java.util.Objects;

/**
 * A single ontology entity, identified by code alone.
 *
 * <p>Only the coded identity ({@code ENT-xxx}) and its slot binding
 * ({@code SLOT-xx}) are stored. Real names are never persisted, so every
 * downstream lookup works on codes alone.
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
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof EntityRecord that)) {
            return false;
        }
        return code.equals(that.code) && slot.equals(that.slot);
    }

    @Override
    public int hashCode() {
        return Objects.hash(code, slot);
    }

    @Override
    public String toString() {
        return "EntityRecord{" + code + "," + slot + "}";
    }
}
