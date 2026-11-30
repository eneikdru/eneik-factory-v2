package com.eneik.ontology;

import java.util.Objects;

/**
 * A single coded ontology entity: an ENT-xxx code bound to a SLOT-xx slot.
 *
 * <p>Only codes are stored. The real name of an entity is never part of this
 * model, so no downstream lookup can accidentally persist or expose it.
 */
public final class OntologyEntity {

    private final String code;
    private final String slot;

    public OntologyEntity(String code, String slot) {
        this.code = Objects.requireNonNull(code, "code");
        this.slot = Objects.requireNonNull(slot, "slot");
    }

    public String code() {
        return code;
    }

    public String slot() {
        return slot;
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof OntologyEntity)) {
            return false;
        }
        OntologyEntity that = (OntologyEntity) other;
        return code.equals(that.code) && slot.equals(that.slot);
    }

    @Override
    public int hashCode() {
        return Objects.hash(code, slot);
    }

    @Override
    public String toString() {
        return "OntologyEntity{" + code + " -> " + slot + "}";
    }
}
