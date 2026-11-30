package com.eneik.factory.weights;

import java.util.List;

/**
 * Read-only source of weighted entities for the operator read model.
 *
 * <p>Deliberately a narrow port rather than a full persistence abstraction: the
 * read model only needs to fetch the current entities of one tier. Implementations
 * are expected to push the tier filter down to the store so that the read model
 * never loads the whole registry or its history.</p>
 */
public interface WeightedEntityRepository {

    /**
     * Returns the current entities of the given tier. Never null; an empty list
     * means the tier currently has no entities.
     */
    List<WeightedEntity> findByTier(Tier tier);
}
