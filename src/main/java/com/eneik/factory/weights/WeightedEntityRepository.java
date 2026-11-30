package com.eneik.factory.weights;

import java.util.stream.Stream;

/**
 * Read-only access to stored weighted entities.
 *
 * <p>Both accessors are streaming so the read model never materializes the full history
 * (BARCAN-TAG-02: the guard must be reachable from the defect it guards).
 */
public interface WeightedEntityRepository {

    /**
     * Stream entities for a single tier. Implementations must not load rows outside the tier.
     */
    Stream<WeightedEntity> streamByTier(Tier tier);

    /**
     * Stream all entities across tiers. Implementations must page/stream rather than
     * loading the entire history into memory at once.
     */
    Stream<WeightedEntity> streamAll();
}
