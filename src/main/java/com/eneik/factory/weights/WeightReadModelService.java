package com.eneik.factory.weights;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Operator read model for effective weights per tier.
 *
 * <p>Contract:</p>
 * <ul>
 *   <li>Results are grouped by tier and, within a tier, sorted by effective
 *       weight descending.</li>
 *   <li>A tier with no entities yields an empty collection with the tier echoed,
 *       not an error.</li>
 *   <li>An unknown tier yields an {@link UnknownTierException}, which the API
 *       boundary maps to a 400-range error.</li>
 *   <li>The repository is queried per tier, so the read model never loads all
 *       history rows to answer a single-tier query.</li>
 * </ul>
 */
public class WeightReadModelService {

    /**
     * Descending by effective weight; ties broken by entity id so the ordering
     * is total and deterministic across runs.
     */
    private static final Comparator<WeightedEntity> BY_WEIGHT_DESC =
            Comparator.comparingDouble(WeightedEntity::effectiveWeight)
                    .reversed()
                    .thenComparing(WeightedEntity::entityId);

    private final WeightedEntityRepository repository;

    public WeightReadModelService(WeightedEntityRepository repository) {
        this.repository = Objects.requireNonNull(repository, "repository");
    }

    /**
     * Returns the read model for a single tier named on the wire.
     *
     * @throws UnknownTierException when {@code tierName} does not designate a tier
     */
    public TierWeightView viewForTier(String tierName) {
        Tier tier = Tier.fromWireName(tierName);
        return viewForTier(tier);
    }

    /**
     * Returns the read model for a single tier.
     */
    public TierWeightView viewForTier(Tier tier) {
        Objects.requireNonNull(tier, "tier");
        List<WeightedEntity> entities = repository.findByTier(tier);
        if (entities == null) {
            entities = List.of();
        }
        List<WeightedEntity> sorted = new ArrayList<>(entities);
        sorted.sort(BY_WEIGHT_DESC);
        return new TierWeightView(tier, sorted);
    }

    /**
     * Returns the read model for every tier, grouped by tier. Every tier is
     * present in the result, including tiers with no entities.
     */
    public Map<Tier, TierWeightView> viewForAllTiers() {
        Map<Tier, TierWeightView> result = new EnumMap<>(Tier.class);
        for (Tier tier : Tier.values()) {
            result.put(tier, viewForTier(tier));
        }
        return result;
    }
}
