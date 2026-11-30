package com.eneik.registry;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.regex.Pattern;

/**
 * Read-only registry lookup service.
 *
 * <p>Resolves a coded entity identifier (e.g. {@code ENT-042}) to its owning slot and coded
 * metadata, and resolves a slot to all of its member codes in stable order.
 *
 * <p>Rigid designation: a code denotes exactly one entity across every call and every
 * environment. No response object carries a real-name field; the registry data source is
 * coded-only by construction.
 */
public final class EntityRegistryService {

    /** Coded identifier shape. Anything else is a malformed request, not a lookup miss. */
    private static final Pattern CODE_PATTERN = Pattern.compile("^ENT-[0-9]{3,6}$");

    private final Map<String, RegistryEntry> byCode;
    private final Map<String, List<String>> codesBySlot;

    public EntityRegistryService(List<RegistryEntry> entries) {
        if (entries == null) {
            throw new IllegalArgumentException("entries must not be null");
        }
        Map<String, RegistryEntry> codeIndex = new LinkedHashMap<>();
        Map<String, List<String>> slotIndex = new TreeMap<>();
        for (RegistryEntry entry : entries) {
            if (entry == null) {
                continue;
            }
            RegistryEntry previous = codeIndex.put(entry.code(), entry);
            if (previous != null) {
                throw new IllegalArgumentException("duplicate code in registry: " + entry.code());
            }
            slotIndex.computeIfAbsent(entry.slot(), k -> new ArrayList<>()).add(entry.code());
        }
        for (List<String> codes : slotIndex.values()) {
            Collections.sort(codes);
        }
        this.byCode = Collections.unmodifiableMap(codeIndex);
        Map<String, List<String>> frozen = new TreeMap<>();
        for (Map.Entry<String, List<String>> e : slotIndex.entrySet()) {
            frozen.put(e.getKey(), Collections.unmodifiableList(e.getValue()));
        }
        this.codesBySlot = Collections.unmodifiableMap(frozen);
    }

    /**
     * Resolve a code to its owning slot and coded metadata.
     *
     * @return the coded resolution, or a coded error identifier; never throws for bad input.
     */
    public ResolutionResult resolveCode(String code) {
        if (code == null || !CODE_PATTERN.matcher(code).matches()) {
            return ResolutionResult.error(ErrorCode.ERR_MALFORMED_CODE);
        }
        RegistryEntry entry = byCode.get(code);
        if (entry == null) {
            return ResolutionResult.error(ErrorCode.ERR_UNKNOWN_CODE);
        }
        return ResolutionResult.found(entry.code(), entry.slot(), entry.metadata());
    }

    /**
     * Resolve a slot to all member codes in stable (lexicographic) order.
     */
    public SlotResult resolveSlot(String slot) {
        if (slot == null || slot.isBlank()) {
            return SlotResult.error(ErrorCode.ERR_MALFORMED_SLOT);
        }
        List<String> codes = codesBySlot.get(slot);
        if (codes == null) {
            return SlotResult.error(ErrorCode.ERR_UNKNOWN_SLOT);
        }
        return SlotResult.found(slot, codes);
    }

    public Optional<RegistryEntry> lookup(String code) {
        if (code == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(byCode.get(code));
    }

    public int size() {
        return byCode.size();
    }

    /** Coded error identifiers. No free-text message ever crosses the boundary. */
    public enum ErrorCode {
        ERR_MALFORMED_CODE,
        ERR_UNKNOWN_CODE,
        ERR_MALFORMED_SLOT,
        ERR_UNKNOWN_SLOT
    }

    /** Immutable coded resolution result. Contains no real-name field by construction. */
    public static final class ResolutionResult {
        private final boolean found;
        private final String code;
        private final String slot;
        private final Map<String, String> metadata;
        private final ErrorCode errorCode;

        private ResolutionResult(boolean found, String code, String slot,
                                 Map<String, String> metadata, ErrorCode errorCode) {
            this.found = found;
            this.code = code;
            this.slot = slot;
            this.metadata = metadata == null
                    ? Collections.emptyMap()
                    : Collections.unmodifiableMap(new LinkedHashMap<>(metadata));
            this.errorCode = errorCode;
        }

        static ResolutionResult found(String code, String slot, Map<String, String> metadata) {
            return new ResolutionResult(true, code, slot, metadata, null);
        }

        static ResolutionResult error(ErrorCode errorCode) {
            return new ResolutionResult(false, null, null, null, errorCode);
        }

        public boolean isFound() {
            return found;
        }

        public String code() {
            return code;
        }

        public String slot() {
            return slot;
        }

        public Map<String, String> metadata() {
            return metadata;
        }

        public ErrorCode errorCode() {
            return errorCode;
        }
    }

    /** Immutable coded slot resolution result. */
    public static final class SlotResult {
        private final boolean found;
        private final String slot;
        private final List<String> codes;
        private final ErrorCode errorCode;

        private SlotResult(boolean found, String slot, List<String> codes, ErrorCode errorCode) {
            this.found = found;
            this.slot = slot;
            this.codes = codes == null ? Collections.emptyList() : codes;
            this.errorCode = errorCode;
        }

        static SlotResult found(String slot, List<String> codes) {
            return new SlotResult(true, slot, codes, null);
        }

        static SlotResult error(ErrorCode errorCode) {
            return new SlotResult(false, null, null, errorCode);
        }

        public boolean isFound() {
            return found;
        }

        public String slot() {
            return slot;
        }

        public List<String> codes() {
            return codes;
        }

        public ErrorCode errorCode() {
            return errorCode;
        }
    }
}
