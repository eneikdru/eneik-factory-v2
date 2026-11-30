package com.eneik.registry;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * The tiered weight metadata model.
 *
 * <p>Built from the tier table (the single source of truth) and the entity
 * registry. Validation happens at construction time so that a contradictory
 * configuration fails at startup rather than silently producing wrong weights.
 */
public final class WeightModel {

    private final Map<String, WeightTier> tiers;
    private final Map<String, EntityWeight> entities;

    private WeightModel(Map<String, WeightTier> tiers, Map<String, EntityWeight> entities) {
        this.tiers = Collections.unmodifiableMap(tiers);
        this.entities = Collections.unmodifiableMap(entities);
    }

    /**
     * Builds and validates the model.
     *
     * @param tierRows    the rows of the tier table
     * @param entityRows  the registered entities (code + tier code)
     * @throws WeightModelValidationException on any deterministic inconsistency
     */
    public static WeightModel load(Collection<WeightTier> tierRows, Collection<EntityTierRow> entityRows) {
        Objects.requireNonNull(tierRows, "tierRows");
        Objects.requireNonNull(entityRows, "entityRows");

        Map<String, WeightTier> tiers = new LinkedHashMap<>();
        for (WeightTier tier : tierRows) {
            if (tiers.put(tier.code(), tier) != null) {
                throw new WeightModelValidationException(tier.code(), "duplicate tier definition");
            }
            if (tier.baseWeight().compareTo(BigDecimal.ZERO) <= 0) {
                throw new WeightModelValidationException(tier.code(), "base weight must be positive");
            }
            if (tier.baseWeight().compareTo(tier.maxWeight()) > 0) {
                throw new WeightModelValidationException(tier.code(), "base weight exceeds maximum weight");
            }
        }

        Map<String, EntityWeight> entities = new LinkedHashMap<>();
        for (EntityTierRow row : entityRows) {
            WeightTier tier = tiers.get(row.tierCode());
            if (tier == null) {
                throw new WeightModelValidationException(row.entityCode(), "unknown tier");
            }
            if (entities.put(row.entityCode(), new EntityWeight(row.entityCode(), tier)) != null) {
                throw new WeightModelValidationException(row.entityCode(), "duplicate entity registration");
            }
        }

        return new WeightModel(tiers, entities);
    }

    public WeightTier tier(String tierCode) {
        return tiers.get(tierCode);
    }

    public EntityWeight entity(String entityCode) {
        return entities.get(entityCode);
    }

    public Map<String, WeightTier> tiers() {
        return tiers;
    }

    public Map<String, EntityWeight> entities() {
        return entities;
    }
}
