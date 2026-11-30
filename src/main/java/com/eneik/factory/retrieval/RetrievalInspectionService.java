package com.eneik.factory.retrieval;

import java.util.List;

/**
 * Read-only service backing the retrieval inspection endpoint.
 */
public final class RetrievalInspectionService {

    private final RetrievalRunRepository repository;

    public RetrievalInspectionService(RetrievalRunRepository repository) {
        this.repository = repository;
    }

    public RetrievalRun getRun(String runId) {
        if (runId == null || runId.isBlank()) {
            throw new IllegalArgumentException("runId must not be blank");
        }
        return repository.findById(runId)
                .orElseThrow(() -> new RetrievalRunNotFoundException(runId));
    }

    public List<RetrievalRun> getHistory(int limit) {
        if (limit <= 0) {
            throw new IllegalArgumentException("limit must be > 0");
        }
        return repository.findHistory(limit);
    }
}
