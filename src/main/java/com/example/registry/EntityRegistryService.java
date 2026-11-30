package com.example.registry;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Read-only coded entity registry lookup service.
 *
 * <p>Resolves a rigid entity code (e.g. {@code ENT-042}) to its owning slot and coded metadata,
 * and resolves a slot to its member codes in stable order. No real-name field exists anywhere in
 * this contract: the registry is code-only by construction, so the leak guarantee holds at the
 * backend layer without any filtering step.
 */
public final class EntityRegistryService {

    /** Rigid code format: ENT- followed by exactly three digits. */
    private static final Pattern CODE_PATTERN = Pattern.compile("^ENT-[0-9]{3}$");

    private final Map<String, EntityRecord> byCode;
    private final Map<String, List<String>> codesBySlot;

    public EntityRegistryService(List<EntityRecord> records) {
        Map<String, EntityRecord> codeIndex = new LinkedHashMap<>();
        Map<String, List<String>> slotIndex = new LinkedHashMap<>();
        for (EntityRecord record : records) {
            codeIndex.put(record.code(), record);
            slotIndex.computeIfAbsent(record.slot(), key -> new ArrayList<>()).add(record.code());
        }
        for (List<String> codes : slotIndex.values()) {
            Collections.sort(codes);
        }
        this.byCode = Collections.unmodifiableMap(codeIndex);
        this.codesBySlot = Collections.unmodifiableMap(slotIndex);
    }

    /**
     * Resolves a code to its owning slot and coded metadata.
     *
     * @throws RegistryException with a coded identifier when the code is malformed or unknown
     */
    public EntityRecord resolveCode(String code) {
        if (code == null || !CODE_PATTERN.matcher(code).matches()) {
            throw new RegistryException(RegistryError.MALFORMED_CODE, "REG-400-MALFORMED-CODE");
        }
        EntityRecord record = byCode.get(code);
        if (record == null) {
            throw new RegistryException(RegistryError.UNKNOWN_CODE, "REG-404-UNKNOWN-CODE");
        }
        return record;
    }

    /**
     * Resolves a slot to all member codes in stable (lexicographic) order.
     *
     * @throws RegistryException with a coded identifier when the slot is malformed or unknown
     */
    public List<String> resolveSlot(String slot) {
        if (slot == null || slot.isBlank()) {
            throw new RegistryException(RegistryError.MALFORMED_SLOT, "REG-400-MALFORMED-SLOT");
        }
        List<String> codes = codesBySlot.get(slot);
        if (codes == null) {
            throw new RegistryException(RegistryError.UNKNOWN_SLOT, "REG-404-UNKNOWN-SLOT");
        }
        return codes;
    }

    /** Returns the coded record for a code, if present, without throwing. */
    public Optional<EntityRecord> findCode(String code) {
        if (code == null || !CODE_PATTERN.matcher(code).matches()) {
            return Optional.empty();
        }
        return Optional.ofNullable(byCode.get(code));
    }
}
