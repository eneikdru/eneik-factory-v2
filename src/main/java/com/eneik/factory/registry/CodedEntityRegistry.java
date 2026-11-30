package com.eneik.factory.registry;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * Registry resolving coded entities (ENT-001..ENT-086) to their slot, tier and
 * weights. Lookup is keyed only by coded identifiers; the registry is immutable
 * after construction so concurrent readers observe identical results.
 */
public final class CodedEntityRegistry {

    public static final int EXPECTED_ENTITY_COUNT = 86;

    private final Map<String, CodedEntity> byId;

    private CodedEntityRegistry(Map<String, CodedEntity> byId) {
        this.byId = Collections.unmodifiableMap(new LinkedHashMap<>(byId));
    }

    /**
     * Builds the canonical registry of ENT-001..ENT-086. Slot assignment cycles
     * through SLOT-00..SLOT-12; tier and weights follow the three-tier model.
     */
    public static CodedEntityRegistry canonical() {
        Map<String, CodedEntity> map = new TreeMap<>();
        for (int i = 1; i <= EXPECTED_ENTITY_COUNT; i++) {
            String entityId = formatEntityId(i);
            String slotId = formatSlotId((i - 1) % 13);
            Tier tier = tierFor(i);
            double base = tier.baseWeight();
            double effective = Math.min(base, tier.ceiling());
            map.put(entityId, new CodedEntity(entityId, slotId, tier, base, effective));
        }
        return new CodedEntityRegistry(map);
    }

    public static CodedEntityRegistry of(Iterable<CodedEntity> entities) {
        Map<String, CodedEntity> map = new TreeMap<>();
        for (CodedEntity entity : entities) {
            map.put(entity.entityId(), entity);
        }
        return new CodedEntityRegistry(map);
    }

    public EntityResolution resolve(String entityId) {
        if (entityId == null) {
            return EntityResolution.notFound("null");
        }
        CodedEntity entity = byId.get(entityId);
        return entity == null ? EntityResolution.notFound(entityId) : EntityResolution.found(entityId, entity);
    }

    public Set<String> resolvableIds() {
        return Collections.unmodifiableSet(byId.keySet());
    }

    public int size() {
        return byId.size();
    }

    static String formatEntityId(int index) {
        return String.format("ENT-%03d", index);
    }

    static String formatSlotId(int index) {
        return String.format("SLOT-%02d", index);
    }

    private static Tier tierFor(int index) {
        if (index <= 40) {
            return Tier.T3;
        }
        if (index <= 70) {
            return Tier.T2;
        }
        return Tier.T1;
    }
}
