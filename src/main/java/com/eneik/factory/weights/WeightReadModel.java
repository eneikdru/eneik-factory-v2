package com.eneik.factory.weights;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * Read model that returns computed effective weights per tier.
 *
 * <p>The model is built from a flat list of {@link WeightedEntity} snapshots. It groups entities
 * by tier and sorts each group by effective weight descending. Tiers with no entities are
 * returned as empty collections so the caller can echo the tier without special-casing.</p>
 */
public final class WeightReadModel {

    private static final Comparator<WeightedEntity> BY_EFFECTIVE_WEIGHT_DESC =
            Comparator.comparingDouble(WeightedEntity::effectiveWeight).reversed()
                    .thenComparing(WeightedEntity::entityId);

    private final Map<Tier, List<WeightedEntity>> byTier;

    private WeightReadModel(Map<Tier, List<WeightedEntity>> byTier) {
        this.byTier = byTier;
    }

    /**
     * Builds the read model from a flat snapshot of entities.
     *
     * @param entities the entities to index; may be empty but not {@code null}
     * @return an immutable read model
     */
    public static WeightReadModel from(List<WeightedEntity> entities) {
        Map<Tier, List<WeightedEntity>> grouped = new EnumMap<>(Tier.class);
        for (Tier tier : Tier.values()) {
            grouped.put(tier, new ArrayList<>());
        }
        for (WeightedEntity entity : entities) {
            grouped.get(entity.tier()).add(entity);
        }
        for (List<WeightedEntity> bucket : grouped.values()) {
            bucket.sort(BY_EFFECTIVE_WEIGHT_DESC);
        }
        return new WeightReadModel(grouped);
    }

    /**
     * Returns the entities of a single tier, sorted by effective weight descending.
     *
     * @param tier the requested tier
     * @return a non-null, possibly empty list
     */
    public List<WeightedEntity> entitiesFor(Tier tier) {
        return List.copyOf(byTier.get(tier));
    }

    /**
     * Returns all tiers in declaration order with their sorted entity lists.
     */
    public Map<Tier, List<WeightedEntity>> allTiers() {
        Map<Tier, List<WeightedEntity>> copy = new EnumMap<>(Tier.class);
        for (Map.Entry<Tier, List<WeightedEntity>> entry : byTier.entrySet()) {
            copy.put(entry.getKey(), List.copyOf(entry.getValue()));
        }
        return copy;
    }
}
