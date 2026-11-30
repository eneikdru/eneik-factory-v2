package com.eneik.factory.registry;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;

/**
 * Read-only registry lookup service. Resolves coded entity ids to their owning
 * slot and coded metadata, and resolves a slot to its member codes in stable
 * ascending order.
 *
 * <p>The coded id is the rigid designator: this service never exposes a
 * real-name field, and every failure is reported as a coded error identifier
 * rather than an exception message, stack trace or file content.</p>
 */
public final class RegistryLookupService {

    /** Coded error identifier for an unknown but well-formed code. */
    public static final String ERROR_ENTITY_NOT_FOUND = "REGISTRY_ENTITY_NOT_FOUND";

    /** Coded error identifier for a malformed or null code. */
    public static final String ERROR_INVALID_CODE = "REGISTRY_INVALID_CODE";

    /** Coded error identifier for an unknown slot. */
    public static final String ERROR_SLOT_NOT_FOUND = "REGISTRY_SLOT_NOT_FOUND";

    private static final Pattern ENTITY_CODE = Pattern.compile("ENT-\\d{3}");
    private static final Pattern SLOT_CODE = Pattern.compile("SLOT-\\d{2}");

    private final CodedEntityRegistry registry;
    private final Map<String, Set<String>> membersBySlot;

    public RegistryLookupService(CodedEntityRegistry registry) {
        this.registry = Objects.requireNonNull(registry, "registry");
        this.membersBySlot = indexMembersBySlot(registry);
    }

    public static RegistryLookupService canonical() {
        return new RegistryLookupService(CodedEntityRegistry.canonical());
    }

    /**
     * Resolves a coded entity id to its owning slot and coded metadata.
     *
     * @return a found lookup result, or a coded error result for malformed or
     *         unknown codes. Never throws for bad input.
     */
    public RegistryLookupResult resolveCode(String code) {
        if (code == null || !ENTITY_CODE.matcher(code).matches()) {
            return RegistryLookupResult.error(ERROR_INVALID_CODE);
        }
        EntityResolution resolution = registry.resolve(code);
        if (!resolution.isFound()) {
            return RegistryLookupResult.error(ERROR_ENTITY_NOT_FOUND);
        }
        return RegistryLookupResult.found(resolution.entity().orElseThrow());
    }

    /**
     * Resolves a slot id to all member codes in stable ascending order.
     *
     * @return a found slot result, or a coded error result for malformed or
     *         unknown slots. Never throws for bad input.
     */
    public SlotResolution resolveSlot(String slotId) {
        if (slotId == null || !SLOT_CODE.matcher(slotId).matches()) {
            return SlotResolution.error(ERROR_INVALID_CODE);
        }
        Set<String> members = membersBySlot.get(slotId);
        if (members == null) {
            return SlotResolution.error(ERROR_SLOT_NOT_FOUND);
        }
        return SlotResolution.found(slotId, members);
    }

    private static Map<String, Set<String>> indexMembersBySlot(CodedEntityRegistry registry) {
        Map<String, Set<String>> index = new LinkedHashMap<>();
        for (String entityId : registry.entityIds()) {
            CodedEntity entity = registry.resolve(entityId).entity().orElseThrow();
            index.computeIfAbsent(entity.slotId(), key -> new TreeSet<>()).add(entity.entityId());
        }
        Map<String, Set<String>> immutable = new LinkedHashMap<>();
        for (Map.Entry<String, Set<String>> entry : index.entrySet()) {
            immutable.put(entry.getKey(), Collections.unmodifiableSet(entry.getValue()));
        }
        return Collections.unmodifiableMap(immutable);
    }
}
