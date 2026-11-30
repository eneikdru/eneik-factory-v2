package com.eneik.registry;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Pattern;

/**
 * Read-only service that resolves codes to slots and slots to member codes.
 *
 * <p>Every consumer works with codes only; the service never exposes a
 * real-name field. Member codes are returned in stable (lexicographic) order.
 */
public final class CodeSlotLookupService {

    private static final Pattern CODE_PATTERN = Pattern.compile("^ENT-[0-9]{3,}$");
    private static final Pattern SLOT_PATTERN = Pattern.compile("^SLOT-[A-Z0-9_-]+$");

    private final Map<String, String> codeToSlot;
    private final Map<String, List<String>> slotToCodes;

    public CodeSlotLookupService(Map<String, String> codeToSlot) {
        this.codeToSlot = new TreeMap<>(codeToSlot);
        Map<String, List<String>> grouped = new TreeMap<>();
        for (Map.Entry<String, String> entry : this.codeToSlot.entrySet()) {
            grouped.computeIfAbsent(entry.getValue(), k -> new ArrayList<>()).add(entry.getKey());
        }
        Map<String, List<String>> sorted = new TreeMap<>();
        for (Map.Entry<String, List<String>> entry : grouped.entrySet()) {
            List<String> codes = new ArrayList<>(entry.getValue());
            codes.sort(String::compareTo);
            sorted.put(entry.getKey(), List.copyOf(codes));
        }
        this.slotToCodes = sorted;
    }

    /** Resolves a code to its owning slot. */
    public CodedResolution resolveCode(String code) {
        if (code == null || !CODE_PATTERN.matcher(code).matches()) {
            throw new RegistryLookupException(RegistryLookupException.MALFORMED_CODE);
        }
        String slot = codeToSlot.get(code);
        if (slot == null) {
            throw new RegistryLookupException(RegistryLookupException.UNKNOWN_CODE);
        }
        return CodedResolution.forCode(code, slot);
    }

    /** Resolves a slot to all of its member codes, in stable order. */
    public CodedResolution resolveSlot(String slot) {
        if (slot == null || !SLOT_PATTERN.matcher(slot).matches()) {
            throw new RegistryLookupException(RegistryLookupException.MALFORMED_SLOT);
        }
        List<String> codes = slotToCodes.get(slot);
        if (codes == null) {
            throw new RegistryLookupException(RegistryLookupException.UNKNOWN_SLOT);
        }
        return CodedResolution.forSlot(slot, codes);
    }
}
