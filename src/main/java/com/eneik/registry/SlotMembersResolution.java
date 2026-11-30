package com.eneik.registry;

import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * Result of resolving a slot to its member codes.
 *
 * <p>Member codes are returned in a stable, deterministic order (lexicographic by code) so that
 * consumers can rely on the ordering. No derived field reconstructs a real entity name.
 */
public final class SlotMembersResolution {

    private final String slot;
    private final List<String> memberCodes;

    public SlotMembersResolution(String slot, List<String> memberCodes) {
        this.slot = Objects.requireNonNull(slot, "slot");
        this.memberCodes = Collections.unmodifiableList(
                Objects.requireNonNull(memberCodes, "memberCodes"));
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
        if (!(other instanceof SlotMembersResolution)) {
            return false;
        }
        SlotMembersResolution that = (SlotMembersResolution) other;
        return slot.equals(that.slot) && memberCodes.equals(that.memberCodes);
    }

    @Override
    public int hashCode() {
        return 31 * slot.hashCode() + memberCodes.hashCode();
    }

    @Override
    public String toString() {
        return "SlotMembersResolution{slot='" + slot + "', memberCodes=" + memberCodes + '}';
    }
}
