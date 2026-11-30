package com.eneik.factory.registry;

import java.util.Collections;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;

/**
 * Result of a slot lookup. Either the slot id with its member codes in stable
 * ascending order, or a coded error identifier. No derived field reconstructs
 * a real name.
 */
public final class SlotResolution {

    private final String slotId;
    private final Set<String> memberCodes;
    private final String errorCode;

    private SlotResolution(String slotId, Set<String> memberCodes, String errorCode) {
        this.slotId = slotId;
        this.memberCodes = memberCodes;
        this.errorCode = errorCode;
    }

    public static SlotResolution found(String slotId, Set<String> memberCodes) {
        Objects.requireNonNull(slotId, "slotId");
        Objects.requireNonNull(memberCodes, "memberCodes");
        Set<String> ordered = Collections.unmodifiableSet(new TreeSet<>(memberCodes));
        return new SlotResolution(slotId, ordered, null);
    }

    public static SlotResolution error(String errorCode) {
        return new SlotResolution(null, Collections.emptySet(), Objects.requireNonNull(errorCode, "errorCode"));
    }

    public boolean isFound() {
        return errorCode == null;
    }

    public Optional<String> slotId() {
        return Optional.ofNullable(slotId);
    }

    public Set<String> memberCodes() {
        return memberCodes;
    }

    public Optional<String> errorCode() {
        return Optional.ofNullable(errorCode);
    }
}
