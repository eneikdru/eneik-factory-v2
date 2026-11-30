package com.eneik.factory.retrieval;

import java.util.List;

/**
 * Backend entry point for retrieval inspection.
 *
 * <p>Contract:
 * <ul>
 *   <li>{@code inspectRun(runId, authenticated)} returns ranked slots with
 *       weights and the tie-break description; unknown run ids raise
 *       {@link RetrievalRunNotFoundException} (404-range).</li>
 *   <li>{@code recentRuns(limit, authenticated)} returns at most {@code limit}
 *       runs with a stable newest-first sort.</li>
 *   <li>Both deny unauthenticated callers via {@link RetrievalInspectionGuard}
 *       before any run data is read.</li>
 * </ul>
 */
public class RetrievalInspectionController {

    private final RetrievalInspectionService service;

    public RetrievalInspectionController(RetrievalInspectionService service) {
        this.service = service;
    }

    /**
     * Inspects a single run.
     *
     * @param runId         the run id to inspect
     * @param authenticated whether the caller is authenticated
     * @return ranked slots with weights and tie-break description
     */
    public RetrievalRunInspection inspectRun(long runId, boolean authenticated) {
        RetrievalInspectionGuard.requireAuthenticated(authenticated);
        return service.inspectRun(runId);
    }

    /**
     * Lists recent runs, newest first.
     *
     * @param limit         requested page size, clamped by the service
     * @param authenticated whether the caller is authenticated
     * @return at most {@code limit} runs
     */
    public List<RetrievalRunSummary> recentRuns(int limit, boolean authenticated) {
        RetrievalInspectionGuard.requireAuthenticated(authenticated);
        return service.recentRuns(limit);
    }
}
