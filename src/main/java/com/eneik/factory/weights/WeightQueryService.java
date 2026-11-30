package com.eneik.factory.weights;

import java.util.List;
import java.util.Optional;

/**
 * Application service backing the operator weight-inspection endpoint.
 *
 * <p>The service resolves the requested tier through its rigid designator and delegates to the
 * {@link WeightReadModel}. An unknown tier is reported as an empty {@link Optional} so the
 * transport layer can translate it into a 400-range contract error.</p>
 */
public final class WeightQueryService {

    private final WeightRepository repository;

    public WeightQueryService(WeightRepository repository) {
        this.repository = repository;
    }

    /**
     * Queries the effective weights for a single tier.
     *
     * @param tierDesignator the raw tier identifier from the request
     * @return the tier and its sorted entities, or empty when the designator is unknown
     */
    public Optional<TierWeights> queryTier(String tierDesignator) {
        Optional<Tier> tier = Tier.fromDesignator(tierDesignator);
        if (tier.isEmpty()) {
            return Optional.empty();
        }
        List<WeightedEntity> entities = repository.findByTier(tier.get());
        WeightReadModel model = WeightReadModel.from(entities);
        return Optional.of(new TierWeights(tier.get(), model.entitiesFor(tier.get())));
    }

    /**
     * Queries all tiers at once.
     */
    public WeightReadModel queryAll() {
        return WeightReadModel.from(repository.findAll());
    }
}
