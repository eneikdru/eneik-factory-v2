package com.eneik.factory.weights;

import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * Operator-facing read model over the effective weights of stored entities.
 *
 * <p>The service is deliberately read-only and computes effective weights through the
 * existing {@link WeightedEntityRepository} contract, so it never loads history rows:
 * only the current weight projection for the requested tier is materialised.</p>
 */
public final class WeightReadModelService {

    private static final Comparator<WeightedEntity> BY_EFFECTIVE_WEIGHT_DESC =
            Comparator.comparingDouble(WeightedEntity::getEffectiveWeight)
                    .reversed()
                    .thenComparing(WeightedEntity::getEntityCode);

    private final WeightedEntityRepository repository;

    public WeightReadModelService(WeightedEntityRepository repository) {
        this.repository = Objects.requireNonNull(repository, "repository");
    }

    /**
     * Returns the effective weights for the given tier, sorted by effective weight descending.
     *
     * @param tierCode the tier code as supplied by the caller (case-insensitive)
     * @return a view echoing the resolved tier and its entities (possibly empty)
     * @throws UnknownTierException if the tier code does not denote a known tier
     */
    public TierWeightView readTier(String tierCode) {
        Tier tier = resolveTier(tierCode);
        List<WeightedEntity> entities = repository.findByTier(tier).stream()
                .sorted(BY_EFFECTIVE_WEIGHT_DESC)
                .toList();
        return new TierWeightView(tier, entities);
    }

    private static Tier resolveTier(String tierCode) {
        if (tierCode == null || tierCode.isBlank()) {
            throw new UnknownTierException(tierCode);
        }
        String normalised = tierCode.trim().toUpperCase(Locale.ROOT);
        for (Tier candidate : Tier.values()) {
            if (candidate.name().equals(normalised)) {
                return candidate;
            }
        }
        throw new UnknownTierException(tierCode);
    }
}
