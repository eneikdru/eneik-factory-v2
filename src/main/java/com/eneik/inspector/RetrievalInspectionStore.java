package com.eneik.inspector;

import java.util.List;
import java.util.Optional;

/**
 * Read-only port used by the retrieval inspection API.
 *
 * <p>Implementations must return slots already ordered by descending
 * effective weight, with the documented tie-break applied, and must return
 * history entries in a stable order (createdAt desc, runId desc).
 */
public interface RetrievalInspectionStore {

    /**
     * @return the run view, or empty when the run id is unknown.
     */
    Optional<RetrievalRunView> findRun(String runId);

    /**
     * @param limit maximum number of runs to return; must be positive.
     * @return at most {@code limit} runs in stable order.
     */
    List<RetrievalRunView> findRecentRuns(int limit);
}
