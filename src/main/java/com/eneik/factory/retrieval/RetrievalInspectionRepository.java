package com.eneik.factory.retrieval;

import java.util.List;
import java.util.Optional;

/**
 * Read-only port for retrieval inspection data.
 *
 * <p>Implementations must return slots already ordered by the deterministic
 * ranking rule documented in {@link RetrievalInspectionService#TIE_BREAK}.
 */
public interface RetrievalInspectionRepository {

    /**
     * Loads the ranked slots of a single run.
     *
     * @return empty when the run id is unknown, otherwise the ranked slots
     */
    Optional<List<RankedSlotView>> findRankedSlots(String runId);

    /**
     * Loads the most recent run ids, newest first, at most {@code limit} entries.
     *
     * <p>The sort is stable: {@code ranked_at DESC, run_id ASC}.
     */
    List<String> findRecentRunIds(int limit);
}
