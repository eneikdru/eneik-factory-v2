package com.eneik.registry;

import java.util.List;
import java.util.Objects;

/**
 * Read-only resolution of a single entity code to its owning slot.
 *
 * <p>Carries only coded metadata: the entity code, the owning slot identifier and
 * the tier label. No real-name field exists on this type by construction, so no
 * response body built from it can leak a real name.</p>
 */
public final class CodedSlotResolution {

    private final String code;
    private final String slot;
    private final String tier;

    public CodedSlotResolution(String code, String slot, String tier) {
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
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof CodedSlotResolution)) {
            return false;
        }
        CodedSlotResolution that = (CodedSlotResolution) other;
        return code.equals(that.code) && slot.equals(that.slot) && tier.equals(that.tier);
    }

    @Override
    public int hashCode() {
        return Objects.hash(code, slot, tier);
    }

    @Override
    public String toString() {
        return "CodedSlotResolution{code='" + code + "', slot='" + slot + "', tier='" + tier + "'}";
    }
}
