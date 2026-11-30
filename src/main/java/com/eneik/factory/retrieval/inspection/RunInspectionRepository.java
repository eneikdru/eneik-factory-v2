package com.eneik.factory.retrieval.inspection;

import java.util.List;
import java.util.Optional;

/**
 * Read-only port for retrieval inspection data.
 *
 * <p>Implementations must return slots already ordered by the deterministic ranking rule
 * (effective weight descending, then entity code ascending, then slot code ascending) so
 * that the service layer does not depend on storage-specific ordering.</p>
 */
public interface RunInspectionRepository {

    /**
     * @return the ranked slots of the run, or empty when the run id is unknown.
     */
    Optional<List<RankedSlotView>> findRankedSlots(String runId);

    /**
     * @param limit maximum number of run ids to return, must be >= 1.
     * @return run ids ordered by a stable, deterministic key (most recent first, then run id).
     */
    List<String> findRecentRunIds(int limit);
}
