package com.eneik.registry;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Builds the canonical coded registry of ENT-001..ENT-086.
 *
 * <p>Assignment is fully deterministic: entity {@code n} maps to slot
 * {@code (n - 1) % 13} and to a tier derived from its position in the coded
 * range. No real names, no randomness, no clock input — the same call always
 * produces the same registry.
 */
public final class DefaultEntityRegistryFactory {

    /** Tier 3 (modern) base weight and ceiling. */
    public static final double T3_BASE_WEIGHT = 5.0;
    public static final double T3_CEILING = 8.0;
    /** Tier 2 (transitional) base weight and ceiling. */
    public static final double T2_BASE_WEIGHT = 2.5;
    public static final double T2_CEILING = 4.0;
    /** Tier 1 (classical floor) base weight and hard ceiling. */
    public static final double T1_BASE_WEIGHT = 1.0;
    public static final double T1_CEILING = 1.5;

    private DefaultEntityRegistryFactory() {
    }

    public static EntityRegistry create() {
        Map<String, CodedEntity> entities = new LinkedHashMap<>();
        for (int n = 1; n <= EntityRegistry.ENTITY_COUNT; n++) {
            String entityId = EntityRegistry.formatEntityId(n);
            String slotId = EntityRegistry.formatSlotId((n - 1) % EntityRegistry.SLOT_COUNT);
            int tier = tierFor(n);
            entities.put(entityId, new CodedEntity(entityId, slotId, tier, baseWeightFor(tier), ceilingFor(tier)));
        }
        return new EntityRegistry(entities);
    }

    static int tierFor(int entityNumber) {
        if (entityNumber <= 29) {
            return 1;
        }
        if (entityNumber <= 57) {
            return 2;
        }
        return 3;
    }

    static double baseWeightFor(int tier) {
        switch (tier) {
            case 1:
                return T1_BASE_WEIGHT;
            case 2:
                return T2_BASE_WEIGHT;
            case 3:
                return T3_BASE_WEIGHT;
            default:
                throw new IllegalArgumentException("unknown tier: " + tier);
        }
    }

    static double ceilingFor(int tier) {
        switch (tier) {
            case 1:
                return T1_CEILING;
            case 2:
                return T2_CEILING;
            case 3:
                return T3_CEILING;
            default:
                throw new IllegalArgumentException("unknown tier: " + tier);
        }
    }
}
