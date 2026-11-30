package com.eneik.factory.weights;

import java.util.List;

/**
 * Read-only projection over stored entities and their effective weights.
 *
 * <p>Implementations must return only the current weight projection for the requested
 * tier. They must not load historical weight rows: the read model is a snapshot of the
 * present, not a replay of the past.</p>
 */
public interface WeightedEntityRepository {

    /**
     * Returns the current weighted entities for the given tier.
     *
     * @param tier the tier to read; never {@code null}
     * @return the entities currently stored for that tier; empty when none exist
     */
    List<WeightedEntity> findByTier(Tier tier);
}
