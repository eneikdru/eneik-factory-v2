package com.eneik.factory.registry;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * Registry resolving coded entities (ENT-001..ENT-086) to their slot, tier and
 * weights. Lookup is keyed only by coded identifier; the registry holds no
 * real-name data. The backing map is built once and never mutated, so
 * concurrent readers always observe identical immutable results.
 */
public final class CodedEntityRegistry {

    public static final int ENTITY_COUNT = 86;
    public static final int SLOT_COUNT = 13;

    private final Map<String, CodedEntity> byId;

    private CodedEntityRegistry(Map<String, CodedEntity> byId) {
        this.byId = Collections.unmodifiableMap(byId);
    }

    /**
     * Builds the canonical registry: ENT-001..ENT-086, each assigned a slot
     * SLOT-00..SLOT-12 and a tier. Assignment is deterministic (index-derived)
     * so the same coded id always resolves to the same record.
     */
    public static CodedEntityRegistry canonical() {
        Map<String, CodedEntity> map = new LinkedHashMap<>();
        for (int i = 1; i <= ENTITY_COUNT; i++) {
            String entityId = formatEntityId(i);
            String slotId = formatSlotId((i - 1) % SLOT_COUNT);
            Tier tier = tierFor(i);
            map.put(entityId, new CodedEntity(entityId, slotId, tier, tier.baseWeight(), tier.weightCeiling()));
        }
        return new CodedEntityRegistry(map);
    }

    /**
     * Resolves a coded id. Unknown ids yield a not-found result rather than an
     * exception or null dereference.
     */
    public EntityResolution resolve(String entityId) {
        if (entityId == null) {
            return EntityResolution.notFound();
        }
        CodedEntity entity = byId.get(entityId);
        return entity == null ? EntityResolution.notFound() : EntityResolution.found(entity);
    }

    /** All resolvable coded ids, in ascending order. */
    public Set<String> entityIds() {
        return Collections.unmodifiableSet(new TreeSet<>(byId.keySet()));
    }

    static String formatEntityId(int index) {
        return String.format("ENT-%03d", index);
    }

    static String formatSlotId(int index) {
        return String.format("SLOT-%02d", index);
    }

    private static Tier tierFor(int index) {
        if (index <= 30) {
            return Tier.T1;
        }
        if (index <= 60) {
            return Tier.T2;
        }
        return Tier.T3;
    }
}
