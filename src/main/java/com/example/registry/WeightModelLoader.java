package com.example.registry;

import java.math.BigDecimal;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Loads the tier table and entity registry into an immutable weight model.
 *
 * <p>Validation is deterministic and fails fast at startup:
 * <ul>
 *   <li>the tier table must contain exactly T1, T2, T3 with the canonical
 *       base/max weights (a contradicting configuration fails);</li>
 *   <li>every entity must reference a known tier;</li>
 *   <li>every entity's base weight must not exceed its own maximum.</li>
 * </ul>
 * Errors name only the offending code.
 */
public final class WeightModelLoader {

    private static final Map<String, BigDecimal[]> CANONICAL_TIERS = canonicalTiers();

    private static Map<String, BigDecimal[]> canonicalTiers() {
        Map<String, BigDecimal[]> tiers = new LinkedHashMap<>();
        tiers.put("T1", new BigDecimal[] { new BigDecimal("1.0"), new BigDecimal("1.5") });
        tiers.put("T2", new BigDecimal[] { new BigDecimal("2.5"), new BigDecimal("4.0") });
        tiers.put("T3", new BigDecimal[] { new BigDecimal("5.0"), new BigDecimal("8.0") });
        return Collections.unmodifiableMap(tiers);
    }

    private WeightModelLoader() {
    }

    /**
     * Builds the weight model from the tier rows and entity tier assignments.
     *
     * @param tierRows        tier code to {base, max} as read from weight_tier
     * @param entityTierCodes entity code to tier code as read from entity_registry
     */
    public static WeightModel load(Map<String, BigDecimal[]> tierRows,
                                   Map<String, String> entityTierCodes) {
        Objects.requireNonNull(tierRows, "tierRows");
        Objects.requireNonNull(entityTierCodes, "entityTierCodes");

        Map<String, WeightTier> tiers = validateTiers(tierRows);
        Map<String, EntityWeight> entities = new LinkedHashMap<>();
        for (Map.Entry<String, String> entry : entityTierCodes.entrySet()) {
            String entityCode = entry.getKey();
            String tierCode = entry.getValue();
            WeightTier tier = tiers.get(tierCode);
            if (tier == null) {
                throw new WeightModelException(entityCode, "unknown tier");
            }
            EntityWeight entity = new EntityWeight(entityCode, tier);
            if (entity.baseWeight().compareTo(entity.maxWeight()) > 0) {
                throw new WeightModelException(entityCode, "base weight above maximum");
            }
            entities.put(entityCode, entity);
        }
        return new WeightModel(tiers, entities);
    }

    private static Map<String, WeightTier> validateTiers(Map<String, BigDecimal[]> tierRows) {
        if (!tierRows.keySet().equals(CANONICAL_TIERS.keySet())) {
            throw new WeightModelException("weight_tier", "tier set mismatch");
        }
        Map<String, WeightTier> tiers = new LinkedHashMap<>();
        for (Map.Entry<String, BigDecimal[]> entry : tierRows.entrySet()) {
            String tierCode = entry.getKey();
            BigDecimal[] values = entry.getValue();
            if (values == null || values.length != 2 || values[0] == null || values[1] == null) {
                throw new WeightModelException(tierCode, "incomplete tier row");
            }
            BigDecimal[] canonical = CANONICAL_TIERS.get(tierCode);
            if (values[0].compareTo(canonical[0]) != 0 || values[1].compareTo(canonical[1]) != 0) {
                throw new WeightModelException(tierCode, "tier weights contradict canonical configuration");
            }
            tiers.put(tierCode, new WeightTier(tierCode, values[0], values[1]));
        }
        return Collections.unmodifiableMap(tiers);
    }

    /** Immutable loaded model. */
    public static final class WeightModel {

        private final Map<String, WeightTier> tiers;
        private final Map<String, EntityWeight> entities;

        WeightModel(Map<String, WeightTier> tiers, Map<String, EntityWeight> entities) {
            this.tiers = Collections.unmodifiableMap(new LinkedHashMap<>(tiers));
            this.entities = Collections.unmodifiableMap(new LinkedHashMap<>(entities));
        }

        public Map<String, WeightTier> tiers() {
            return tiers;
        }

        public Map<String, EntityWeight> entities() {
            return entities;
        }

        public EntityWeight entity(String entityCode) {
            EntityWeight entity = entities.get(entityCode);
            if (entity == null) {
                throw new WeightModelException(entityCode, "unregistered entity");
            }
            return entity;
        }
    }
}
