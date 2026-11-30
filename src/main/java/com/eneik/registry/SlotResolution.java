package com.eneik.registry;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * Coded resolution of a single slot.
 *
 * <p>Carries the slot identifier and its member codes in stable ascending order. No derived field
 * reconstructs a real name.
 */
public final class SlotResolution {

    private final String slot;
    private final List<String> memberCodes;

    public SlotResolution(String slot, List<String> memberCodes) {
        this.slot = Objects.requireNonNull(slot, "slot");
        Objects.requireNonNull(memberCodes, "memberCodes");
        List<String> copy = new ArrayList<>(memberCodes);
        Collections.sort(copy);
        this.memberCodes = Collections.unmodifiableList(copy);
    }

    public String slot() {
        return slot;
    }

    public List<String> memberCodes() {
        return memberCodes;
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof SlotResolution)) {
            return false;
        }
        SlotResolution that = (SlotResolution) other;
        return slot.equals(that.slot) && memberCodes.equals(that.memberCodes);
    }

    @Override
    public int hashCode() {
        return Objects.hash(slot, memberCodes);
    }

    @Override
    public String toString() {
        return "SlotResolution{slot='" + slot + "', memberCodes=" + memberCodes + '}';
    }
}
