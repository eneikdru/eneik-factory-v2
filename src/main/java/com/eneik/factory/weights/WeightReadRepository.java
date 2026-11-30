package com.eneik.factory.weights;

import java.util.List;

/**
 * Port for the operator weight read model.
 *
 * <p>Implementations must return only the projection needed for inspection and
 * must not materialise entity history. The port is intentionally free of any
 * persistence-framework type so that the contract stays stable across storage
 * backends.
 */
public interface WeightReadRepository {

    /**
     * Returns the stored entities for a single tier, ordered by effective weight
     * descending. Implementations must return an empty list for a tier that has
     * no entities; they must never return null.
     *
     * @param tier the tier to inspect, never null
     * @return immutable list of rows, possibly empty
     */
    List<WeightedEntityRow> findByTier(WeightTier tier);
}
