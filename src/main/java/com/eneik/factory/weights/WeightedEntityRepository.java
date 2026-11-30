package com.eneik.factory.weights;

import java.util.List;

/**
 * Read-side port for the effective-weight read model.
 *
 * <p>Implementations must return entities for a single tier already ordered by effective
 * weight descending, and must not materialise the full history of the registry: the
 * ordering and the tier filter belong to the storage layer, not to the caller.
 */
public interface WeightedEntityRepository {

    /**
     * Returns the entities of one tier, ordered by effective weight descending.
     *
     * <p>Returns an empty list when the tier holds no entities. Never returns {@code null}.
     *
     * @param tier the tier to read, never {@code null}
     * @return the tier's entities in descending effective-weight order
     */
    List<WeightedEntity> findByTierOrderByEffectiveWeightDesc(Tier tier);
}
