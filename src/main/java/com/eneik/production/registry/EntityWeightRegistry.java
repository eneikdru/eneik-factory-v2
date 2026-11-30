package com.eneik.production.registry;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Loads entity weight metadata from a single tier table and validates it.
 *
 * <p>Invariants enforced at load time:
 * <ul>
 *   <li>every entity declares a known tier (T1, T2 or T3);</li>
 *   <li>base weight does not exceed the entity's own maximum weight;</li>
 *   <li>the tier table itself matches the canonical T1/T2/T3 values.</li>
 * </ul>
 *
 * <p>Validation failures are deterministic and name only the entity code.
 */
public final class EntityWeightRegistry {

    /** Immutable per-entity weight record. */
    public static final class EntityWeight {
        private final String code;
        private final String tier;
        private final double baseWeight;
        private final double maxWeight;

        public EntityWeight(String code, String tier, double baseWeight, double maxWeight) {
            this.code = code;
            this.tier = tier;
            this.baseWeight = baseWeight;
            this.maxWeight = maxWeight;
        }

        public String code() {
            return code;
        }

        public String tier() {
            return tier;
        }

        public double baseWeight() {
            return baseWeight;
        }

        public double maxWeight() {
            return maxWeight;
        }
    }

    private final Map<String, EntityWeight> entities;

    private EntityWeightRegistry(Map<String, EntityWeight> entities) {
        this.entities = Collections.unmodifiableMap(entities);
    }

    public Map<String, EntityWeight> entities() {
        return entities;
    }

    public EntityWeight require(String code) {
        EntityWeight weight = entities.get(code);
        if (weight == null) {
            throw new IllegalArgumentException("Unknown entity: " + code);
        }
        return weight;
    }

    /**
     * Builds a registry from raw entity declarations, resolving tier weights
     * from the single {@link TierTable}.
     *
     * @param declarations entity code to tier code
     * @return validated registry
     */
    public static EntityWeightRegistry load(Map<String, String> declarations) {
        validateTierTable();
        Map<String, EntityWeight> resolved = new LinkedHashMap<>();
        for (Map.Entry<String, String> entry : declarations.entrySet()) {
            String entityCode = entry.getKey();
            String tierCode = entry.getValue();
            TierTable.Tier tier = TierTable.tiers().get(tierCode);
            if (tier == null) {
                throw new IllegalArgumentException("Invalid entity: " + entityCode);
            }
            if (tier.baseWeight() > tier.maxWeight()) {
                throw new IllegalArgumentException("Invalid entity: " + entityCode);
            }
            resolved.put(entityCode,
                    new EntityWeight(entityCode, tier.code(), tier.baseWeight(), tier.maxWeight()));
        }
        return new EntityWeightRegistry(resolved);
    }

    private static void validateTierTable() {
        TierTable.Tier t1 = TierTable.require(TierTable.T1);
        TierTable.Tier t2 = TierTable.require(TierTable.T2);
        TierTable.Tier t3 = TierTable.require(TierTable.T3);
        if (t1.baseWeight() != 1.0d || t1.maxWeight() != 1.5d
                || t2.baseWeight() != 2.5d || t2.maxWeight() != 4.0d
                || t3.baseWeight() != 5.0d || t3.maxWeight() != 8.0d) {
            throw new IllegalStateException("Tier table configuration is invalid");
        }
    }
}
