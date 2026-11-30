package com.eneik.factory.weights;

import java.util.List;

/**
 * Port for reading entity weight snapshots.
 *
 * <p>Implementations must return only the fields required by the read model and must not load
 * full entity history rows.</p>
 */
public interface WeightRepository {

    /**
     * Returns the weight snapshots for a single tier.
     */
    List<WeightedEntity> findByTier(Tier tier);

    /**
     * Returns the weight snapshots for all tiers.
     */
    List<WeightedEntity> findAll();
}
