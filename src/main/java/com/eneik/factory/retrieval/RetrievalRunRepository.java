package com.eneik.factory.retrieval;

import java.util.List;
import java.util.Optional;

/**
 * Read-only access to retrieval runs.
 *
 * <p>Implementations must return history in a stable total order:
 * {@code rankedAt} descending, then {@code runId} ascending. The secondary key
 * is required because two runs may share the same timestamp and an unstable
 * order would make paging non-reproducible.
 */
public interface RetrievalRunRepository {

    Optional<RetrievalRun> findById(String runId);

    List<RetrievalRun> findHistory(int limit);
}
