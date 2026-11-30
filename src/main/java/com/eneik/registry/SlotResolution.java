package com.eneik.registry;

import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.SortedSet;
import java.util.TreeSet;

/**
 * Result of resolving a slot to its member entity codes.
 *
 * <p>Member codes are held in a {@link TreeSet}, so iteration order is the natural ascending order
 * of the coded identifiers and is stable across calls and across JVM runs. The type carries only
 * coded identifiers: there is no derived field from which a real name could be reconstructed.
 */
public final class SlotResolution {

    private final String slotId;
    private final SortedSet<String> memberCodes;

    private SlotResolution(String slotId, SortedSet<String> memberCodes) {
        this.slotId = Objects.requireNonNull(slotId, "slotId");
        this.memberCodes = Collections.unmodifiableSortedSet(new TreeSet<>(memberCodes));
    }

    public static SlotResolution of(String slotId, Iterable<String> memberCodes) {
        Objects.requireNonNull(memberCodes, "memberCodes");
        SortedSet<String> sorted = new TreeSet<>();
        for (String code : memberCodes) {
            sorted.add(Objects.requireNonNull(code, "memberCode"));
        }
        return new SlotResolution(slotId, sorted);
    }

    public String slotId() {
        return slotId;
    }

    /**
     * Member entity codes in stable ascending order.
     */
    public List<String> memberCodes() {
        return List.copyOf(memberCodes);
    }

    public int size() {
        return memberCodes.size();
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
        return slotId.equals(that.slotId) && memberCodes.equals(that.memberCodes);
    }

    @Override
    public int hashCode() {
        return Objects.hash(slotId, memberCodes);
    }

    @Override
    public String toString() {
        return "SlotResolution{slotId='" + slotId + "', memberCodes=" + memberCodes + '}';
    }
}
