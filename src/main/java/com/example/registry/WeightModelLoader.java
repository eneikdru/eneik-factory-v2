package com.example.registry;

import java.math.BigDecimal;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Loads the tier table and the entity weight rows, validating them at startup.
 *
 * <p>Validation is deterministic and fails fast: an unknown tier, a base weight above
 * the entity's own maximum, or a tier table that contradicts the canonical ordering
 * aborts startup with a {@link WeightModelValidationException} naming the entity code.
 */
public final class WeightModelLoader {

    private final WeightModelRepository repository;

    public WeightModelLoader(WeightModelRepository repository) {
        this.repository = Objects.requireNonNull(repository, "repository");
    }

    /**
     * Loads and validates the whole weight model.
     *
     * @return immutable map of entity code to its resolved tier
     * @throws WeightModelValidationException when any row is inconsistent
     */
    public Map<String, WeightTier> load() {
        Map<String, WeightTier> tiers = new LinkedHashMap<>();
        for (WeightTier tier : repository.loadTiers()) {
            tiers.put(tier.tierCode(), tier);
        }
        validateTierTable(tiers);

        Map<String, WeightTier> resolved = new LinkedHashMap<>();
        List<EntityWeightRow> rows = repository.loadEntityWeights();
        for (EntityWeightRow row : rows) {
            WeightTier tier = tiers.get(row.tierCode());
            if (tier == null) {
                throw new WeightModelValidationException(row.entityCode(), "unknown tier");
            }
            if (row.baseWeight().compareTo(row.maxWeight()) > 0) {
                throw new WeightModelValidationException(row.entityCode(), "base weight above maximum");
            }
            if (row.maxWeight().compareTo(tier.maxWeight()) > 0) {
                throw new WeightModelValidationException(row.entityCode(), "maximum above tier ceiling");
            }
            resolved.put(row.entityCode(), tier);
        }
        return Collections.unmodifiableMap(resolved);
    }

    private void validateTierTable(Map<String, WeightTier> tiers) {
        requireTier(tiers, "T3", new BigDecimal("5.0"), new BigDecimal("8.0"));
        requireTier(tiers, "T2", new BigDecimal("2.5"), new BigDecimal("4.0"));
        requireTier(tiers, "T1", new BigDecimal("1.0"), new BigDecimal("1.5"));
    }

    private void requireTier(Map<String, WeightTier> tiers, String code, BigDecimal base, BigDecimal max) {
        WeightTier tier = tiers.get(code);
        if (tier == null) {
            throw new WeightModelValidationException(code, "tier missing from tier table");
        }
        if (tier.baseWeight().compareTo(base) != 0 || tier.maxWeight().compareTo(max) != 0) {
            throw new WeightModelValidationException(code, "tier table contradicts canonical ordering");
        }
    }
}
