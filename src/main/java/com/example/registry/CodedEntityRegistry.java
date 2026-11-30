package com.example.registry;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Read-only registry that resolves codes to slots and slots to member codes.
 *
 * <p>Invariant: this type never stores or exposes a real-name field. Only coded
 * identifiers (code, slot, metadata) cross its boundary.
 */
public final class CodedEntityRegistry {

    private final Map<String, RegistryEntry> byCode;
    private final Map<String, List<String>> codesBySlot;

    public CodedEntityRegistry(List<RegistryEntry> entries) {
        Map<String, RegistryEntry> codeIndex = new LinkedHashMap<>();
        Map<String, List<String>> slotIndex = new LinkedHashMap<>();
        for (RegistryEntry entry : entries) {
            codeIndex.put(entry.code(), entry);
            slotIndex.computeIfAbsent(entry.slot(), k -> new ArrayList<>()).add(entry.code());
        }
        for (List<String> codes : slotIndex.values()) {
            Collections.sort(codes);
        }
        this.byCode = Collections.unmodifiableMap(codeIndex);
        Map<String, List<String>> frozen = new LinkedHashMap<>();
        for (Map.Entry<String, List<String>> e : slotIndex.entrySet()) {
            frozen.put(e.getKey(), Collections.unmodifiableList(e.getValue()));
        }
        this.codesBySlot = Collections.unmodifiableMap(frozen);
    }

    /**
     * Resolves a code to its owning slot and coded metadata.
     *
     * @throws RegistryException with a coded identifier on malformed or unknown input
     */
    public RegistryEntry resolveCode(String code) {
        if (code == null || !code.matches("ENT-[0-9]{3,}")) {
            throw new RegistryException(RegistryError.MALFORMED_CODE);
        }
        RegistryEntry entry = byCode.get(code);
        if (entry == null) {
            throw new RegistryException(RegistryError.UNKNOWN_CODE);
        }
        return entry;
    }

    /**
     * Resolves a slot to all member codes in stable (lexicographic) order.
     *
     * @throws RegistryException with a coded identifier on malformed or unknown input
     */
    public List<String> resolveSlot(String slot) {
        if (slot == null || !slot.matches("SLOT-[0-9]{3,}")) {
            throw new RegistryException(RegistryError.MALFORMED_SLOT);
        }
        List<String> codes = codesBySlot.get(slot);
        if (codes == null) {
            throw new RegistryException(RegistryError.UNKNOWN_SLOT);
        }
        return codes;
    }

    public Optional<RegistryEntry> findCode(String code) {
        return Optional.ofNullable(byCode.get(code));
    }
}
