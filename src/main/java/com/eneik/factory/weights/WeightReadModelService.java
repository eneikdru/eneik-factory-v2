package com.eneik.factory.weights;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Operator read model for effective weights per tier.
 *
 * <p>Contract (see docs/api/effective-weights.openapi.yaml):
 * <ul>
 *   <li>Results are grouped by tier and, within a tier, sorted by effective weight descending.</li>
 *   <li>A tier with no entities yields an empty collection with the tier echoed, never an error.</li>
 *   <li>An unknown tier yields a 400-range contract-conformant error ({@link UnknownTierException}).</li>
 *   <li>The response is produced without loading all history rows: the repository is asked for a
 *       single tier at a time and only the current effective weight projection is read.</li>
 * </ul>
 */
public class WeightReadModelService {

    private static final Comparator<WeightedEntity> BY_EFFECTIVE_WEIGHT_DESC =
            Comparator.comparingDouble(WeightedEntity::effectiveWeight).reversed()
                    .thenComparing(WeightedEntity::entityId);

    private final WeightedEntityRepository repository;

    public WeightReadModelService(WeightedEntityRepository repository) {
        this.repository = Objects.requireNonNull(repository, "repository");
    }

    /**
     * Returns the effective-weight read model for every known tier, in tier declaration order.
     */
    public List<TierWeightView> readAllTiers() {
        List<TierWeightView> views = new ArrayList<>();
        for (Tier tier : Tier.values()) {
            views.add(readTier(tier));
        }
        return views;
    }

    /**
     * Returns the effective-weight read model for a single tier.
     *
     * @param tierCode the tier code as supplied by the caller (e.g. {@code T1}, {@code T2}, {@code T3})
     * @throws UnknownTierException if the tier code does not designate a known tier
     */
    public TierWeightView readTier(String tierCode) {
        return readTier(parseTier(tierCode));
    }

    /**
     * Returns the effective-weight read model for a single tier.
     *
     * <p>An empty tier is a valid result: the tier is echoed with an empty entity collection.
     */
    public TierWeightView readTier(Tier tier) {
        Objects.requireNonNull(tier, "tier");
        List<WeightedEntity> entities = new ArrayList<>(repository.findByTier(tier));
        entities.sort(BY_EFFECTIVE_WEIGHT_DESC);
        return new TierWeightView(tier, entities);
    }

    /**
     * Returns the read model grouped by tier, keyed by tier, with each group sorted by effective
     * weight descending. Every known tier is present, including empty ones.
     */
    public Map<Tier, TierWeightView> readGroupedByTier() {
        Map<Tier, TierWeightView> grouped = new EnumMap<>(Tier.class);
        for (TierWeightView view : readAllTiers()) {
            grouped.put(view.tier(), view);
        }
        return grouped;
    }

    private static Tier parseTier(String tierCode) {
        if (tierCode == null || tierCode.isBlank()) {
            throw new UnknownTierException(tierCode);
        }
        try {
            return Tier.valueOf(tierCode.trim().toUpperCase(java.util.Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new UnknownTierException(tierCode);
        }
    }
}
