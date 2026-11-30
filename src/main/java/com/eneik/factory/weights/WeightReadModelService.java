package com.eneik.factory.weights;

import java.util.Objects;

/**
 * Operator-facing read model for effective weights per tier.
 *
 * <p>Contract:
 * <ul>
 *   <li>results are grouped by tier and sorted by effective weight descending;</li>
 *   <li>a tier with no entities yields an empty collection with the tier echoed;</li>
 *   <li>an unknown tier identifier yields {@link UnknownTierException}, which the
 *       transport layer maps to a 400-range error.</li>
 * </ul>
 */
public final class WeightReadModelService {

    private final WeightReadRepository repository;

    public WeightReadModelService(WeightReadRepository repository) {
        this.repository = Objects.requireNonNull(repository, "repository");
    }

    /**
     * Returns the effective weights for a single tier.
     *
     * @param tierIdentifier external tier identifier, e.g. {@code T3}
     * @return the tier view, never null
     * @throws UnknownTierException when the identifier does not name a tier
     */
    public TierWeightView viewTier(String tierIdentifier) {
        WeightTier tier = WeightTier.fromIdentifier(tierIdentifier)
                .orElseThrow(() -> new UnknownTierException(tierIdentifier));
        return new TierWeightView(tier, repository.findByTier(tier));
    }
}
