package com.eneik.registry;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * Read-only resolution of a slot to all of its member entity codes.
 *
 * <p>Member codes are held in a stable, lexicographically sorted order so that
 * repeated resolutions of the same slot produce identical responses. Only codes
 * are exposed; no derived field reconstructs a real name.</p>
 */
public final class CodedMemberResolution {

    private final String slot;
    private final List<String> memberCodes;

    public CodedMemberResolution(String slot, List<String> memberCodes) {
        this.slot = Objects.requireNonNull(slot, "slot");
        Objects.requireNonNull(memberCodes, "memberCodes");
        List<String> sorted = new ArrayList<>(memberCodes);
        Collections.sort(sorted);
        this.memberCodes = Collections.unmodifiableList(sorted);
    }

    public String getSlot() {
        return slot;
    }

    public List<String> getMemberCodes() {
        return memberCodes;
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof CodedMemberResolution)) {
            return false;
        }
        CodedMemberResolution that = (CodedMemberResolution) other;
        return slot.equals(that.slot) && memberCodes.equals(that.memberCodes);
    }

    @Override
    public int hashCode() {
        return Objects.hash(slot, memberCodes);
    }

    @Override
    public String toString() {
        return "CodedMemberResolution{slot='" + slot + "', memberCodes=" + memberCodes + "}";
    }
}
