package com.eneik.factory.weights;

import java.util.List;

/**
 * Read-only access to stored weighted entities.
 *
 * <p>Implementations must answer {@link #findByTier(Tier)} with a bounded, tier-indexed
 * query that does not load full history rows. The read model relies on this to satisfy
 * the "large registry" acceptance criterion.
 */
public interface WeightedEntityRepository {

    /**
     * Returns the current weighted entities for a single tier.
     *
     * @param tier the tier to query; never null
     * @return the entities in that tier; empty when the tier holds none
     */
    List<WeightedEntity> findByTier(Tier tier);
}
