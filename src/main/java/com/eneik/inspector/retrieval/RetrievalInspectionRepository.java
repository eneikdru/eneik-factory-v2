package com.eneik.inspector.retrieval;

import java.util.List;
import java.util.Optional;

/**
 * Read-only source of ranked retrieval results for inspection.
 *
 * <p>Implementations must be side-effect free: this repository is only ever
 * queried, never written, by the inspection API.</p>
 */
public interface RetrievalInspectionRepository {

    /**
     * @return the ranked result for {@code runId}, or empty when no such run exists.
     */
    Optional<RetrievalRunView> findByRunId(String runId);

    /**
     * @param limit maximum number of runs to return; must be positive.
     * @return at most {@code limit} runs, ordered by runId ascending (stable sort).
     */
    List<RetrievalRunView> findHistory(int limit);
}
