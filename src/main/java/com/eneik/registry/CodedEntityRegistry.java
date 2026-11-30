package com.eneik.registry;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * Registry resolving coded entities (ENT-001..ENT-086) to their slot, tier and
 * weights.
 *
 * <p>Resolution is keyed only by coded identifiers. The backing map is built
 * once and never mutated afterwards, so concurrent readers always observe the
 * same immutable {@link CodedEntity} instances.
 */
public final class CodedEntityRegistry {

    public static final int ENTITY_COUNT = 86;
    public static final int SLOT_COUNT = 13;

    private final Map<String, CodedEntity> byId;

    private CodedEntityRegistry(Map<String, CodedEntity> byId) {
        this.byId = Collections.unmodifiableMap(byId);
    }

    /**
     * Builds the canonical registry: exactly ENT-001..ENT-086, each mapped to
     * one of SLOT-00..SLOT-12 and a tier.
     */
    public static CodedEntityRegistry canonical() {
        Map<String, CodedEntity> map = new LinkedHashMap<>();
        for (int i = 1; i <= ENTITY_COUNT; i++) {
            String entityId = formatEntityId(i);
            String slotId = formatSlotId((i - 1) % SLOT_COUNT);
            Tier tier = tierFor(i);
            map.put(entityId, new CodedEntity(entityId, slotId, tier, tier.baseWeight(), tier.ceiling()));
        }
        return new CodedEntityRegistry(map);
    }

    /**
     * Resolves a coded id. Never throws for an unknown id and never returns
     * null — an unknown id yields a not-found result.
     */
    public RegistryLookup lookup(String codedId) {
        if (codedId == null) {
            return RegistryLookup.notFound(null);
        }
        CodedEntity entity = byId.get(codedId);
        return entity == null ? RegistryLookup.notFound(codedId) : RegistryLookup.found(entity);
    }

    /** All resolvable coded ids, in ascending order. */
    public Set<String> allIds() {
        return Collections.unmodifiableSet(new TreeSet<>(byId.keySet()));
    }

    public int size() {
        return byId.size();
    }

    static String formatEntityId(int ordinal) {
        return String.format("ENT-%03d", ordinal);
    }

    static String formatSlotId(int slotOrdinal) {
        return String.format("SLOT-%02d", slotOrdinal);
    }

    /**
     * Deterministic tier assignment: the modern T3 layer covers the first
     * third of the range, T2 the next third, T1 the classical floor.
     */
    static Tier tierFor(int ordinal) {
        int third = ENTITY_COUNT / 3;
        if (ordinal <= third) {
            return Tier.T3;
        }
        if (ordinal <= third * 2) {
            return Tier.T2;
        }
        return Tier.T1;
    }
}
