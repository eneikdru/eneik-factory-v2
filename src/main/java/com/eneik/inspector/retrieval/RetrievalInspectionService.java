package com.eneik.inspector.retrieval;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

/**
 * Read-only service backing the retrieval inspection API.
 */
@Service
public class RetrievalInspectionService {

    static final int MAX_HISTORY_LIMIT = 100;

    private final RetrievalInspectionRepository repository;

    public RetrievalInspectionService(RetrievalInspectionRepository repository) {
        this.repository = repository;
    }

    /**
     * @throws ResponseStatusException with 404 when the run does not exist.
     */
    public RetrievalRunView getRun(String runId) {
        return repository.findByRunId(runId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "No retrieval result for run " + runId));
    }

    public List<RetrievalRunView> getHistory(int limit) {
        int effectiveLimit = Math.min(Math.max(limit, 1), MAX_HISTORY_LIMIT);
        return repository.findHistory(effectiveLimit);
    }
}
