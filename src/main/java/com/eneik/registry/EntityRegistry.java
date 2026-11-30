package com.eneik.registry;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;

/**
 * Registry service resolving coded entities and slots.
 *
 * <p>Resolution is keyed only by coded identifiers. The registry is immutable after construction,
 * so concurrent readers always observe identical results.
 */
public final class EntityRegistry {

    public static final int ENTITY_COUNT = 86;
    public static final int SLOT_COUNT = 13;

    private final Map<String, EntityRecord> byEntityId;

    private EntityRegistry(Map<String, EntityRecord> byEntityId) {
        this.byEntityId = Collections.unmodifiableMap(new LinkedHashMap<>(byEntityId));
    }

    /**
     * Builds the canonical registry covering ENT-001..ENT-086 across SLOT-00..SLOT-12.
     *
     * <p>Entities are distributed round-robin over the slots and assigned a tier by position:
     * the first third is T3, the second third T2, the remainder T1. Effective weight starts at the
     * tier base weight.
     */
    public static EntityRegistry canonical() {
        Map<String, EntityRecord> records = new LinkedHashMap<>();
        for (int index = 1; index <= ENTITY_COUNT; index++) {
            String entityId = formatEntityId(index);
            String slotId = formatSlotId((index - 1) % SLOT_COUNT);
            Tier tier = tierFor(index);
            records.put(entityId, new EntityRecord(entityId, slotId, tier, tier.baseWeight(), tier.baseWeight()));
        }
        return new EntityRegistry(records);
    }

    public static EntityRegistry of(Map<String, EntityRecord> records) {
        Objects.requireNonNull(records, "records");
        return new EntityRegistry(records);
    }

    /**
     * Resolves a coded entity id. Unknown ids yield a not-found result, never an exception.
     */
    public RegistryLookupResult lookup(String entityId) {
        Objects.requireNonNull(entityId, "entityId");
        EntityRecord record = byEntityId.get(entityId);
        if (record == null) {
            return RegistryLookupResult.notFound(entityId);
        }
        return RegistryLookupResult.found(entityId, record);
    }

    /**
     * Returns all resolvable coded entity ids in ascending order.
     */
    public Set<String> entityIds() {
        return Collections.unmodifiableSet(new TreeSet<>(byEntityId.keySet()));
    }

    public static String formatEntityId(int index) {
        if (index < 1 || index > ENTITY_COUNT) {
            throw new IllegalArgumentException("entity index out of range: " + index);
        }
        return String.format("ENT-%03d", index);
    }

    public static String formatSlotId(int index) {
        if (index < 0 || index >= SLOT_COUNT) {
            throw new IllegalArgumentException("slot index out of range: " + index);
        }
        return String.format("SLOT-%02d", index);
    }

    private static Tier tierFor(int index) {
        int third = ENTITY_COUNT / 3;
        if (index <= third) {
            return Tier.T3;
        }
        if (index <= third * 2) {
            return Tier.T2;
        }
        return Tier.T1;
    }
}
