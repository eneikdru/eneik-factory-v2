package com.example.registry;

import java.util.Objects;

/**
 * A single catalogue entry reduced to codes only: an ENT-xxx code bound to a SLOT-xx code.
 *
 * <p>No real name, label or free text is retained anywhere in this model. The tier is kept
 * because the weighted registry needs it, and it is itself a coded value (T1/T2/T3).
 */
public final class OntologyEntity {

    private final String code;
    private final String slot;
    private final String tier;

    public OntologyEntity(String code, String slot, String tier) {
        this.code = Objects.requireNonNull(code, "code");
        this.slot = Objects.requireNonNull(slot, "slot");
        this.tier = Objects.requireNonNull(tier, "tier");
    }

    public String getCode() {
        return code;
    }

    public String getSlot() {
        return slot;
    }

    public String getTier() {
        return tier;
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
        return code.equals(other.code) && slot.equals(other.slot) && tier.equals(other.tier);
    }

    @Override
    public int hashCode() {
        return Objects.hash(code, slot, tier);
    }

    @Override
    public String toString() {
        return "OntologyEntity{" + code + "->" + slot + "," + tier + "}";
    }
}
