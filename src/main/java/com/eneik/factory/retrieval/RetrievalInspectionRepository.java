package com.eneik.factory.retrieval;

import java.util.List;
import java.util.Optional;

/**
 * Read-only access to a run's ranked retrieval slots.
 *
 * <p>Implementations must return slots ordered by descending effective weight,
 * with ties broken by ascending entity code, so the ordering is stable across
 * repeated calls.
 */
public interface RetrievalInspectionRepository {

    /** Returns the ranked slots for a run, or empty when the run is unknown. */
    Optional<RetrievalInspection> findByRunId(String runId);

    /**
     * Returns the most recent run ids, newest first, capped at {@code limit}.
     * The sort is stable: equal timestamps fall back to ascending run id.
     */
    List<String> recentRunIds(int limit);
}
