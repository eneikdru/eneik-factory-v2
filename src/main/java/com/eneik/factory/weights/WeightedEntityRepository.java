package com.eneik.factory.weights;

import java.util.stream.Stream;

/**
 * Narrow read port for the effective-weight read model.
 *
 * <p>The port exposes only a per-tier stream so the read model cannot
 * accidentally materialize the full entity history (BARCAN-TAG-02:
 * rigid designator for the read path). Implementations are expected to
 * push the tier filter down to the storage layer.
 */
public interface WeightedEntityRepository {

    /**
     * Streams the stored entities for a single tier.
     * The caller owns the returned stream and must close it.
     */
    Stream<WeightedEntity> streamByTier(Tier tier);
}
