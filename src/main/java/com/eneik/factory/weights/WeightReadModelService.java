package com.eneik.factory.weights;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Stream;

/**
 * Operator-facing read model for effective weights per tier.
 *
 * <p>Contract (rigid designators, BARCAN-TAG-02):
 * <ul>
 *   <li>Results are grouped by {@link Tier} and each group is sorted by
 *       effective weight descending.</li>
 *   <li>A tier with no entities yields an empty collection with the tier
 *       echoed, never an error.</li>
 *   <li>An unknown tier yields {@link UnknownTierException} (400-range).</li>
 *   <li>The read model never loads full history: it consumes a per-tier
 *       stream from {@link WeightedEntityRepository}.</li>
 * </ul>
 */
public class WeightReadModelService {

    private static final Comparator<WeightedEntity> BY_EFFECTIVE_WEIGHT_DESC =
            Comparator.comparingDouble(WeightedEntity::effectiveWeight).reversed()
                    .thenComparing(WeightedEntity::entityCode);

    private final WeightedEntityRepository repository;

    public WeightReadModelService(WeightedEntityRepository repository) {
        this.repository = Objects.requireNonNull(repository, "repository");
    }

    /**
     * Returns the effective-weight view for every known tier, in tier order.
     * Tiers with no entities are present with an empty collection.
     */
    public List<TierWeightView> readAllTiers() {
        List<TierWeightView> views = new ArrayList<>(Tier.values().length);
        for (Tier tier : Tier.values()) {
            views.add(readTier(tier));
        }
        return views;
    }

    /**
     * Returns the effective-weight view for a single tier.
     *
     * @throws UnknownTierException if {@code tierCode} does not designate a known tier
     */
    public TierWeightView readTier(String tierCode) {
        return readTier(Tier.fromCode(tierCode));
    }

    /**
     * Returns the effective-weight view for a single tier.
     * An empty tier is echoed with an empty collection, never an error.
     */
    public TierWeightView readTier(Tier tier) {
        Objects.requireNonNull(tier, "tier");
        List<WeightedEntity> entities;
        try (Stream<WeightedEntity> stream = repository.streamByTier(tier)) {
            entities = stream.sorted(BY_EFFECTIVE_WEIGHT_DESC).toList();
        }
        return new TierWeightView(tier, entities);
    }

    /**
     * Returns the effective-weight views for the requested tiers, preserving
     * request order. Unknown tiers are rejected before any repository access.
     */
    public List<TierWeightView> readTiers(List<String> tierCodes) {
        Objects.requireNonNull(tierCodes, "tierCodes");
        Map<Tier, TierWeightView> resolved = new EnumMap<>(Tier.class);
        List<Tier> order = new ArrayList<>(tierCodes.size());
        for (String code : tierCodes) {
            Tier tier = Tier.fromCode(code);
            order.add(tier);
        }
        List<TierWeightView> views = new ArrayList<>(order.size());
        for (Tier tier : order) {
            TierWeightView view = resolved.get(tier);
            if (view == null) {
                view = readTier(tier);
                resolved.put(tier, view);
            }
            views.add(view);
        }
        return views;
    }
}
