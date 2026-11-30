package com.eneik.factory.weights;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * Operator read model for effective weights per tier.
 *
 * <p>Contract (BARCAN-TAG-02, rigid designator):
 * <ul>
 *   <li>Results are grouped by {@link Tier} and sorted by effective weight descending.</li>
 *   <li>A tier with no entities yields an empty collection with the tier echoed, never an error.</li>
 *   <li>An unknown tier is a contract violation and raises {@link UnknownTierException}.</li>
 *   <li>The read model never loads full history: it delegates to
 *       {@link WeightedEntityRepository#findByTier(Tier)} which is expected to be a
 *       bounded, indexed query.</li>
 * </ul>
 */
public class WeightReadModelService {

    /** Stable ordering: effective weight descending, then entity code ascending. */
    private static final Comparator<WeightedEntity> BY_EFFECTIVE_WEIGHT_DESC =
            Comparator.comparingDouble(WeightedEntity::effectiveWeight)
                    .reversed()
                    .thenComparing(WeightedEntity::entityCode);

    private final WeightedEntityRepository repository;

    public WeightReadModelService(WeightedEntityRepository repository) {
        if (repository == null) {
            throw new IllegalArgumentException("repository must not be null");
        }
        this.repository = repository;
    }

    /**
     * Returns the effective-weight view for a single tier.
     *
     * @param tierCode raw tier designator as received from the API boundary (e.g. "T1", "T2", "T3")
     * @return the tier view, with an empty entity list when the tier holds no entities
     * @throws UnknownTierException when the tier designator is not one of the known tiers
     */
    public TierWeightView viewForTier(String tierCode) {
        Tier tier = Tier.fromCode(tierCode);
        List<WeightedEntity> entities = new ArrayList<>(repository.findByTier(tier));
        entities.sort(BY_EFFECTIVE_WEIGHT_DESC);
        return new TierWeightView(tier, entities);
    }

    /**
     * Returns the effective-weight view for every known tier, grouped by tier.
     *
     * <p>Every known tier is present in the result, including tiers with no entities,
     * so the operator can always see the full three-tier shape.
     */
    public Map<Tier, TierWeightView> viewAllTiers() {
        Map<Tier, TierWeightView> views = new EnumMap<>(Tier.class);
        for (Tier tier : Tier.values()) {
            List<WeightedEntity> entities = new ArrayList<>(repository.findByTier(tier));
            entities.sort(BY_EFFECTIVE_WEIGHT_DESC);
            views.put(tier, new TierWeightView(tier, entities));
        }
        return views;
    }
}
