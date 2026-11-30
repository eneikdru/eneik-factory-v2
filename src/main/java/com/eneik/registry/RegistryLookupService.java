package com.eneik.registry;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;

/**
 * Read-only registry lookup service.
 *
 * <p>Resolves coded entity ids to their owning slot and coded metadata, and resolves slots to
 * their member codes in stable order. All failures are reported as coded error identifiers; no
 * real name, file content, or stack trace is ever part of a result or an error.
 */
public final class RegistryLookupService {

    private static final Pattern ENTITY_CODE = Pattern.compile("ENT-\\d{3}");
    private static final Pattern SLOT_CODE = Pattern.compile("SLOT-\\d{2,3}");

    private final EntityRegistry registry;

    public RegistryLookupService(EntityRegistry registry) {
        this.registry = Objects.requireNonNull(registry, "registry");
    }

    /**
     * Resolves a coded entity id to its owning slot and coded metadata.
     *
     * @throws RegistryLookupException with {@link RegistryErrorCode#MALFORMED_CODE} when the code
     *     does not match the coded identifier shape, or {@link RegistryErrorCode#ENTITY_NOT_FOUND}
     *     when the code is well-formed but unknown.
     */
    public EntityResolution resolveEntity(String code) {
        Objects.requireNonNull(code, "code");
        if (!ENTITY_CODE.matcher(code).matches()) {
            throw new RegistryLookupException(RegistryErrorCode.MALFORMED_CODE, code);
        }
        RegistryLookupResult result = registry.lookup(code);
        if (!result.isFound()) {
            throw new RegistryLookupException(RegistryErrorCode.ENTITY_NOT_FOUND, code);
        }
        EntityRecord record = result.record().orElseThrow();
        return new EntityResolution(
                record.entityId(),
                record.slotId(),
                record.tier(),
                record.baseWeight(),
                record.effectiveWeight());
    }

    /**
     * Resolves a coded slot id to its member codes in stable ascending order.
     *
     * @throws RegistryLookupException with {@link RegistryErrorCode#MALFORMED_SLOT} when the slot
     *     does not match the coded slot shape, or {@link RegistryErrorCode#SLOT_NOT_FOUND} when the
     *     slot is well-formed but has no members.
     */
    public SlotResolution resolveSlot(String slot) {
        Objects.requireNonNull(slot, "slot");
        if (!SLOT_CODE.matcher(slot).matches()) {
            throw new RegistryLookupException(RegistryErrorCode.MALFORMED_SLOT, slot);
        }
        Set<String> members = new TreeSet<>();
        for (String entityId : registry.entityIds()) {
            EntityRecord record = registry.lookup(entityId).record().orElseThrow();
            if (record.slotId().equals(slot)) {
                members.add(record.entityId());
            }
        }
        if (members.isEmpty()) {
            throw new RegistryLookupException(RegistryErrorCode.SLOT_NOT_FOUND, slot);
        }
        return new SlotResolution(slot, new ArrayList<>(members));
    }
}
