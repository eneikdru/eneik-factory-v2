package com.eneik.retrieval;

/**
 * Lifecycle status of a single retrieval run.
 *
 * <p>A run that lost one or more slots during loading is recorded as
 * {@link #DEGRADED} (with the offending slot id persisted) rather than
 * {@link #FAILED}: the run still produced a usable selection set, so the
 * evidence must remain queryable for later calibration.</p>
 */
public enum RetrievalRunStatus {
    COMPLETED,
    DEGRADED,
    FAILED
}
