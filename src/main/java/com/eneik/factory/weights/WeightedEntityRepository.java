package com.eneik.factory.weights;

import java.util.stream.Stream;

/**
 * Read-side port for stored weighted entities.
 *
 * <p>Implementations must stream per tier so the read model never loads all history rows
 * into memory at once.
 */
public interface WeightedEntityRepository {

    /**
     * Streams the entities stored for the given tier.
     */
    Stream<WeightedEntity> streamByTier(Tier tier);
}
