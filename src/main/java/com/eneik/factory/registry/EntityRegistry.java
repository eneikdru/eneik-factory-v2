package com.eneik.factory.registry;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * Registry resolving coded entities ENT-001..ENT-086 to slot, tier and weight.
 *
 * <p>Immutable after construction: the backing map is never mutated, so
 * concurrent readers observe identical results (BARCAN-TAG-02 idempotent GET
 * semantics; Stalnaker common ground). Lookups are keyed only by coded
 * identifiers.
 */
public final class EntityRegistry {

    public static final int ENTITY_COUNT = 86;
    public static final int SLOT_COUNT = 13;

    private final Map<String, CodedEntity> byId;

    private EntityRegistry(Map<String, CodedEntity> byId) {
        this.byId = Collections.unmodifiableMap(byId);
    }

    /**
     * Builds the canonical registry: ENT-001..ENT-086, each assigned a slot
     * SLOT-00..SLOT-12 and a tier. Assignment is deterministic (no randomness,
     * no clock), so every caller sees the same table.
     */
    public static EntityRegistry canonical() {
        Map<String, CodedEntity> map = new LinkedHashMap<>();
        for (int i = 1; i <= ENTITY_COUNT; i++) {
            String id = formatEntityId(i);
            String slot = formatSlotId((i - 1) % SLOT_COUNT);
            Tier tier = tierFor(i);
            map.put(id, new CodedEntity(id, slot, tier, tier.baseWeight()));
        }
        return new EntityRegistry(map);
    }

    static String formatEntityId(int ordinal) {
        return String.format("ENT-%03d", ordinal);
    }

    static String formatSlotId(int ordinal) {
        return String.format("SLOT-%02d", ordinal);
    }

    static Tier tierFor(int ordinal) {
        if (ordinal <= 28) {
            return Tier.T1;
        }
        if (ordinal <= 57) {
            return Tier.T2;
        }
        return Tier.T3;
    }

    /**
     * Resolves a coded id. Unknown ids return a not-found result.
     */
    public RegistryLookup lookup(String codedId) {
        if (codedId == null) {
            return RegistryLookup.notFound("");
        }
        CodedEntity entity = byId.get(codedId);
        if (entity == null) {
            return RegistryLookup.notFound(codedId);
        }
        return RegistryLookup.found(entity);
    }

    /**
     * All resolvable coded ids, sorted ascending.
     */
    public Set<String> resolvableIds() {
        return Collections.unmodifiableSet(new TreeSet<>(byId.keySet()));
    }

    public int size() {
        return byId.size();
    }
}
