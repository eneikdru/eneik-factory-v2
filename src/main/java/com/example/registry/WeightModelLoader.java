package com.example.registry;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Loads the tier table and the entity registry, validating both against each other.
 *
 * <p>Atomic: either the whole registry is accepted or nothing is. Idempotent: loading the
 * same input twice yields an equal registry. The expected tier values are supplied by the
 * caller (in production, read from the tier table) so that this class holds no numeric
 * tier constant of its own.</p>
 */
public final class WeightModelLoader {

    private final Map<String, TierWeight> tiers;

    public WeightModelLoader(List<TierWeight> tierRows) {
        Objects.requireNonNull(tierRows, "tierRows");
        Map<String, TierWeight> byCode = new LinkedHashMap<>();
        for (TierWeight row : tierRows) {
            if (byCode.put(row.tierCode(), row) != null) {
                throw new WeightModelException("tier " + row.tierCode() + " is declared more than once");
            }
        }
        this.tiers = Collections.unmodifiableMap(byCode);
    }

    /**
     * Validates that the tier table matches the expected values exactly.
     * A configuration contradicting the expected values fails here, at startup.
     */
    public void validateTierTable(List<TierWeight> expected) {
        Objects.requireNonNull(expected, "expected");
        if (expected.size() != tiers.size()) {
            throw new WeightModelException("tier table does not match the expected tier set");
        }
        for (TierWeight want : expected) {
            TierWeight have = tiers.get(want.tierCode());
            if (have == null) {
                throw new WeightModelException("tier " + want.tierCode() + " is missing from the tier table");
            }
            if (have.baseWeight().compareTo(want.baseWeight()) != 0
                    || have.maxWeight().compareTo(want.maxWeight()) != 0) {
                throw new WeightModelException("tier " + want.tierCode() + " contradicts the expected weights");
            }
        }
    }

    /**
     * Ingests raw entity rows, resolving each entity's weights from the tier table.
     * Fails deterministically, naming the entity code only, on an unknown tier or a
     * base weight above the entity's own maximum.
     */
    public List<EntityWeight> loadEntities(List<RawEntity> rawEntities) {
        Objects.requireNonNull(rawEntities, "rawEntities");
        List<EntityWeight> loaded = new ArrayList<>(rawEntities.size());
        for (RawEntity raw : rawEntities) {
            TierWeight tier = tiers.get(raw.tierCode());
            if (tier == null) {
                throw new WeightModelException("entity " + raw.entityCode() + " has an unknown tier");
            }
            BigDecimal base = raw.baseWeight() == null ? tier.baseWeight() : raw.baseWeight();
            BigDecimal max = raw.maxWeight() == null ? tier.maxWeight() : raw.maxWeight();
            if (base.signum() <= 0 || max.signum() <= 0) {
                throw new WeightModelException("entity " + raw.entityCode() + " has a non-positive weight");
            }
            if (base.compareTo(max) > 0) {
                throw new WeightModelException("entity " + raw.entityCode() + " has base weight above its maximum");
            }
            if (max.compareTo(tier.maxWeight()) > 0) {
                throw new WeightModelException("entity " + raw.entityCode() + " exceeds its tier maximum");
            }
            loaded.add(new EntityWeight(raw.entityCode(), tier.tierCode(), base, max));
        }
        return Collections.unmodifiableList(loaded);
    }

    /** Raw entity row as read from the registry data set, before tier resolution. */
    public record RawEntity(String entityCode, String tierCode, BigDecimal baseWeight, BigDecimal maxWeight) {
        public RawEntity {
            Objects.requireNonNull(entityCode, "entityCode");
            Objects.requireNonNull(tierCode, "tierCode");
        }
    }
}
