package com.eneik.factory.retrieval;

import java.util.Objects;

/**
 * Header of a persisted retrieval run.
 *
 * <p>A run is either clean ({@code degraded == false}, no failed slot) or
 * degraded ({@code degraded == true}, exactly one failed slot id). The
 * constructor enforces that invariant so the database check constraint can
 * never be violated by application code.
 */
public final class RetrievalRunRecord {

    private final String runId;
    private final String queryHash;
    private final boolean degraded;
    private final String failedSlotId;
    private final String tieBreak;

    private RetrievalRunRecord(
            String runId,
            String queryHash,
            boolean degraded,
            String failedSlotId,
            String tieBreak) {
        this.runId = runId;
        this.queryHash = queryHash;
        this.degraded = degraded;
        this.failedSlotId = failedSlotId;
        this.tieBreak = tieBreak;
    }

    public static RetrievalRunRecord clean(String runId, String queryHash, String tieBreak) {
        return new RetrievalRunRecord(
                requireText(runId, "runId"),
                requireText(queryHash, "queryHash"),
                false,
                null,
                requireText(tieBreak, "tieBreak"));
    }

    public static RetrievalRunRecord degraded(
            String runId, String queryHash, String failedSlotId, String tieBreak) {
        return new RetrievalRunRecord(
                requireText(runId, "runId"),
                requireText(queryHash, "queryHash"),
                true,
                requireText(failedSlotId, "failedSlotId"),
                requireText(tieBreak, "tieBreak"));
    }

    public String runId() {
        return runId;
    }

    public String queryHash() {
        return queryHash;
    }

    public boolean degraded() {
        return degraded;
    }

    public String failedSlotId() {
        return failedSlotId;
    }

    public String tieBreak() {
        return tieBreak;
    }

    private static String requireText(String value, String field) {
        Objects.requireNonNull(value, field + " must not be null");
        if (value.isBlank()) {
            throw new IllegalArgumentException(field + " must not be blank");
        }
        return value;
    }
}
