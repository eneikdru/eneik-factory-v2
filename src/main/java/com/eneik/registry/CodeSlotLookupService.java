package com.eneik.registry;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

/**
 * Read-only registry lookup service.
 *
 * <p>Resolves entity codes to their owning slot and slots to their member codes. The service is
 * constructed from a fixed, immutable snapshot of coded entries; it performs no mutation and
 * exposes no real-name field. All failures surface as {@link RegistryLookupException} carrying a
 * stable {@link RegistryErrorCode} identifier.
 */
public final class CodeSlotLookupService {

    private final Map<String, CodeSlotResolution> byCode;
    private final Map<String, List<String>> codesBySlot;

    /**
     * @param entries coded registry entries; each entry must carry a non-blank code and slot.
     */
    public CodeSlotLookupService(List<CodeSlotResolution> entries) {
        Objects.requireNonNull(entries, "entries");
        Map<String, CodeSlotResolution> codeIndex = new LinkedHashMap<>();
        Map<String, List<String>> slotIndex = new TreeMap<>();
        for (CodeSlotResolution entry : entries) {
            Objects.requireNonNull(entry, "entry");
            codeIndex.put(entry.code(), entry);
            slotIndex.computeIfAbsent(entry.slot(), key -> new ArrayList<>()).add(entry.code());
        }
        for (List<String> members : slotIndex.values()) {
            Collections.sort(members);
        }
        this.byCode = Collections.unmodifiableMap(codeIndex);
        Map<String, List<String>> frozen = new LinkedHashMap<>();
        for (Map.Entry<String, List<String>> e : slotIndex.entrySet()) {
            frozen.put(e.getKey(), Collections.unmodifiableList(e.getValue()));
        }
        this.codesBySlot = Collections.unmodifiableMap(frozen);
    }

    /**
     * Resolve an entity code to its owning slot and coded metadata.
     *
     * @param code the entity code, e.g. {@code ENT-042}
     * @return the coded resolution
     * @throws RegistryLookupException with {@link RegistryErrorCode#MALFORMED_CODE} for blank or
     *     malformed input, or {@link RegistryErrorCode#UNKNOWN_CODE} when no entry matches
     */
    public CodeSlotResolution resolveCode(String code) {
        if (code == null || code.isBlank()) {
            throw new RegistryLookupException(RegistryErrorCode.MALFORMED_CODE);
        }
        CodeSlotResolution resolution = byCode.get(code);
        if (resolution == null) {
            throw new RegistryLookupException(RegistryErrorCode.UNKNOWN_CODE);
        }
        return resolution;
    }

    /**
     * Resolve a slot to all of its member codes in stable (lexicographic) order.
     *
     * @param slot the slot identifier
     * @return the coded slot resolution
     * @throws RegistryLookupException with {@link RegistryErrorCode#MALFORMED_SLOT} for blank input,
     *     or {@link RegistryErrorCode#UNKNOWN_SLOT} when no slot matches
     */
    public SlotMembersResolution resolveSlot(String slot) {
        if (slot == null || slot.isBlank()) {
            throw new RegistryLookupException(RegistryErrorCode.MALFORMED_SLOT);
        }
        List<String> members = codesBySlot.get(slot);
        if (members == null) {
            throw new RegistryLookupException(RegistryErrorCode.UNKNOWN_SLOT);
        }
        return new SlotMembersResolution(slot, members);
    }
}
