package com.eneik.registry;

import java.util.List;
import java.util.Objects;

/**
 * Read-only, coded-only resolution result.
 *
 * <p>Deliberately carries no real-name field: only the rigid code, the owning
 * slot and the coded metadata needed by consumers. This is the backend half of
 * the leak guarantee (BARCAN-TAG-02 rigid designation).
 */
public final class CodedResolution {

    private final String code;
    private final String slot;
    private final List<String> memberCodes;

    private CodedResolution(String code, String slot, List<String> memberCodes) {
        this.code = Objects.requireNonNull(code, "code");
        this.slot = Objects.requireNonNull(slot, "slot");
        this.memberCodes = List.copyOf(Objects.requireNonNull(memberCodes, "memberCodes"));
    }

    /** Resolution of a single code to its owning slot. */
    public static CodedResolution forCode(String code, String slot) {
        return new CodedResolution(code, slot, List.of());
    }

    /** Resolution of a slot to all of its member codes, in stable order. */
    public static CodedResolution forSlot(String slot, List<String> memberCodes) {
        return new CodedResolution(slot, slot, memberCodes);
    }

    public String code() {
        return code;
    }

    public String slot() {
        return slot;
    }

    public List<String> memberCodes() {
        return memberCodes;
    }

    @Override
    public String toString() {
        return "CodedResolution{code='" + code + "', slot='" + slot + "', memberCodes=" + memberCodes + "}";
    }
}
