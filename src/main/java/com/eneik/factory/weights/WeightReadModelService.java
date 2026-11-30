package com.eneik.factory.weights;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * Operator read model for effective weights per tier.
 *
 * <p>Contract (rigid designators, BARCAN-TAG-02):
 * <ul>
 *   <li>Results are grouped by tier and sorted by effective weight descending.</li>
 *   <li>A tier with no entities yields an empty collection with the tier echoed.</li>
 *   <li>An unknown tier is a contract violation and raises {@link UnknownTierException}
 *       (mapped to a 400-range error at the API boundary).</li>
 *   <li>Entities are streamed from the repository per tier, so the response is produced
 *       without loading all history rows.</li>
 * </ul>
 */
public final class WeightReadModelService {

    private static final Comparator<WeightedEntity> BY_EFFECTIVE_WEIGHT_DESC =
            Comparator.comparingDouble(WeightedEntity::effectiveWeight).reversed()
                    .thenComparing(WeightedEntity::entityId);

    private final WeightedEntityRepository repository;

    public WeightReadModelService(WeightedEntityRepository repository) {
        this.repository = Objects.requireNonNull(repository, "repository");
    }

    /**
     * Returns the effective-weight view for a single tier.
     *
     * @param tierName the rigid tier designator (e.g. {@code T1}, {@code T2}, {@code T3})
     * @return a view echoing the tier and listing its entities sorted by effective weight descending
     * @throws UnknownTierException if {@code tierName} is not a known tier
     */
    public TierWeightView readTier(String tierName) {
        Tier tier = Tier.fromDesignator(tierName);
        List<WeightedEntity> entities = new ArrayList<>();
        try (var stream = repository.streamByTier(tier)) {
            stream.forEach(entities::add);
        }
        entities.sort(BY_EFFECTIVE_WEIGHT_DESC);
        return new TierWeightView(tier, entities);
    }

    /**
     * Returns the effective-weight view for every known tier, each grouped and sorted.
     */
    public List<TierWeightView> readAllTiers() {
        List<TierWeightView> views = new ArrayList<>();
        for (Tier tier : Tier.values()) {
            views.add(readTier(tier.designator()));
        }
        return views;
    }
}
