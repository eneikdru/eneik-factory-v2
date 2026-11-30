package com.eneik.factory.retrieval;

import java.util.List;

/**
 * Persistence port for retrieval telemetry.
 *
 * <p>Contract: a completed retrieval run is stored as one {@code retrieval_run}
 * row plus its {@code retrieval_selection} rows, written in a single
 * transaction. A run whose slot load failed is stored with
 * {@code degraded = true} and the offending slot id, never as a failed run.
 */
public interface RetrievalTelemetryRepository {

    /**
     * Persist a completed retrieval run together with all of its selections.
     *
     * @param run        run header (id, tie-break, degraded marker)
     * @param selections selections in the order they were ranked
     * @throws RetrievalTelemetryException when the run cannot be stored
     */
    void saveRun(RetrievalRunRecord run, List<RetrievalSelection> selections)
            throws RetrievalTelemetryException;

    /**
     * Return all selections of a run ordered by effective weight descending,
     * then by rank position ascending.
     */
    List<RetrievalSelection> findSelectionsByRunId(String runId)
            throws RetrievalTelemetryException;

    /**
     * Purge runs older than the retention window. Selections are removed by
     * the {@code ON DELETE CASCADE} foreign key, so newer runs keep their
     * referential integrity.
     *
     * @return number of purged runs
     */
    int purgeRunsOlderThan(java.time.Instant cutoff) throws RetrievalTelemetryException;
}
