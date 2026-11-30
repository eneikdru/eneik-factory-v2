package com.eneik.factory.registry;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;

/**
 * Registry resolving coded entities (ENT-001..ENT-086) and their slots (SLOT-00..SLOT-12).
 *
 * <p>Lookup is keyed only by coded identifiers. The registry is built once, is never mutated
 * afterwards, and every returned {@link CodedEntity} is immutable, so concurrent readers always
 * observe identical results (referential transparency).
 */
public final class EntityRegistry {

    public static final int ENTITY_COUNT = 86;
    public static final int SLOT_COUNT = 13;

    private static final int TIER_T1 = 1;
    private static final int TIER_T2 = 2;
    private static final int TIER_T3 = 3;

    private final Map<String, CodedEntity> byEntityId;

    private EntityRegistry(Map<String, CodedEntity> byEntityId) {
        this.byEntityId = Collections.unmodifiableMap(byEntityId);
    }

    /**
     * Builds the canonical registry: exactly ENT-001..ENT-086, each assigned a slot in
     * SLOT-00..SLOT-12 and a tier with its base weight and hard ceiling.
     *
     * <p>Slot assignment is deterministic: entity {@code n} (1-based) maps to
     * {@code SLOT-((n - 1) % 13)}. Tier assignment is deterministic by ordinal band:
     * the first third is T3, the second third T2, the remainder T1.
     */
    public static EntityRegistry canonical() {
        Map<String, CodedEntity> map = new LinkedHashMap<>();
        for (int n = 1; n <= ENTITY_COUNT; n++) {
            String entityId = formatEntityId(n);
            String slotId = formatSlotId((n - 1) % SLOT_COUNT);
            int tier = tierForOrdinal(n);
            map.put(entityId, new CodedEntity(entityId, slotId, tier, baseWeightFor(tier), ceilingFor(tier)));
        }
        return new EntityRegistry(map);
    }

    /**
     * Resolves a coded entity id. Returns {@link Optional#empty()} for unknown ids instead of
     * throwing or returning null.
     */
    public Optional<CodedEntity> resolve(String entityId) {
        if (entityId == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(byEntityId.get(entityId));
    }

    /** All resolvable coded entity ids, in ascending order. */
    public Set<String> entityIds() {
        return Collections.unmodifiableSet(new TreeSet<>(byEntityId.keySet()));
    }

    public int size() {
        return byEntityId.size();
    }

    static String formatEntityId(int ordinal) {
        return String.format("ENT-%03d", ordinal);
    }

    static String formatSlotId(int slotIndex) {
        return String.format("SLOT-%02d", slotIndex);
    }

    private static int tierForOrdinal(int ordinal) {
        int band = (ordinal - 1) * 3 / ENTITY_COUNT;
        if (band == 0) {
            return TIER_T3;
        }
        if (band == 1) {
            return TIER_T2;
        }
        return TIER_T1;
    }

    private static double baseWeightFor(int tier) {
        switch (tier) {
            case TIER_T3:
                return 5.0d;
            case TIER_T2:
                return 2.5d;
            default:
                return 1.0d;
        }
    }

    private static double ceilingFor(int tier) {
        switch (tier) {
            case TIER_T3:
                return 8.0d;
            case TIER_T2:
                return 4.0d;
            default:
                return 1.5d;
        }
    }
}
