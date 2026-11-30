package com.eneik.registry.ontology;

import java.util.Objects;

/**
 * A single coded ontology entity: an ENT-xxx code bound to exactly one SLOT-xx.
 * No real name is ever stored here - the code is the whole identity.
 */
public final class OntologyEntity {

    private final String code;
    private final String slot;

    public OntologyEntity(String code, String slot) {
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
        if (!(o instanceof OntologyEntity)) {
            return false;
        }
        OntologyEntity other = (OntologyEntity) o;
        return code.equals(other.code) && slot.equals(other.slot);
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
