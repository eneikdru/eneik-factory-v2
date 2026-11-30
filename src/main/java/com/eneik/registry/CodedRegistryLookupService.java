package com.eneik.registry;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.regex.Pattern;

/**
 * Read-only service that resolves entity codes to owning slots and slots to member
 * codes.
 *
 * <p>Every consumer works exclusively with codes. The service never exposes a
 * real-name field: {@link CodedSlotResolution} and {@link CodedMemberResolution}
 * carry only codes, slot identifiers and tier labels. Failures are reported as
 * coded {@link RegistryLookupException}s with a stable error identifier and an
 * HTTP status, never with a stack trace or file content.</p>
 *
 * <p>Codes are rigid designators (BARCAN-TAG-02): the same code always denotes the
 * same entity across every resolution, and slot membership is returned in a
 * stable, lexicographically sorted order.</p>
 */
public final class CodedRegistryLookupService {

    private static final Pattern CODE_PATTERN = Pattern.compile("^ENT-[0-9]{3,}$");
    private static final Pattern SLOT_PATTERN = Pattern.compile("^SLOT-[A-Z0-9_-]+$");

    private final Map<String, CodedSlotResolution> byCode;
    private final Map<String, List<String>> membersBySlot;

    /**
     * Builds the lookup index from coded slot resolutions.
     *
     * @param resolutions the coded resolutions to index; each code must be unique
     */
    public CodedRegistryLookupService(List<CodedSlotResolution> resolutions) {
        Objects.requireNonNull(resolutions, "resolutions");
        Map<String, CodedSlotResolution> codeIndex = new LinkedHashMap<>();
        Map<String, List<String>> slotIndex = new TreeMap<>();
        for (CodedSlotResolution resolution : resolutions) {
            Objects.requireNonNull(resolution, "resolution");
            CodedSlotResolution previous = codeIndex.put(resolution.getCode(), resolution);
            if (previous != null) {
                throw new IllegalArgumentException("duplicate code: " + resolution.getCode());
            }
            slotIndex.computeIfAbsent(resolution.getSlot(), key -> new ArrayList<>())
                    .add(resolution.getCode());
        }
        this.byCode = Collections.unmodifiableMap(codeIndex);
        Map<String, List<String>> frozen = new TreeMap<>();
        for (Map.Entry<String, List<String>> entry : slotIndex.entrySet()) {
            List<String> codes = new ArrayList<>(entry.getValue());
            Collections.sort(codes);
            frozen.put(entry.getKey(), Collections.unmodifiableList(codes));
        }
        this.membersBySlot = Collections.unmodifiableMap(frozen);
    }

    /**
     * Resolves an entity code to its owning slot and coded metadata.
     *
     * @param code the entity code, e.g. {@code ENT-042}
     * @return the coded slot resolution
     * @throws RegistryLookupException with {@code REGISTRY_MALFORMED_CODE} (400) when the
     *                                 code is null or malformed, or {@code REGISTRY_UNKNOWN_CODE}
     *                                 (404) when the code is well-formed but unknown
     */
    public CodedSlotResolution resolveCode(String code) {
        if (code == null || !CODE_PATTERN.matcher(code).matches()) {
            throw RegistryLookupException.malformedCode();
        }
        CodedSlotResolution resolution = byCode.get(code);
        if (resolution == null) {
            throw RegistryLookupException.unknownCode();
        }
        return resolution;
    }

    /**
     * Resolves a slot to all of its member entity codes in stable order.
     *
     * @param slot the slot identifier, e.g. {@code SLOT-CORE}
     * @return the coded member resolution
     * @throws RegistryLookupException with {@code REGISTRY_MALFORMED_CODE} (400) when the
     *                                 slot is null or malformed, or {@code REGISTRY_UNKNOWN_SLOT}
     *                                 (404) when the slot is well-formed but unknown
     */
    public CodedMemberResolution resolveSlot(String slot) {
        if (slot == null || !SLOT_PATTERN.matcher(slot).matches()) {
            throw RegistryLookupException.malformedCode();
        }
        List<String> members = membersBySlot.get(slot);
        if (members == null) {
            throw RegistryLookupException.unknownSlot();
        }
        return new CodedMemberResolution(slot, members);
    }
}
