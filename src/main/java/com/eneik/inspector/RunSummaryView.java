package com.eneik.inspector;

import java.time.Instant;
import java.util.Objects;

/**
 * One run entry in the run history response.
 *
 * <p>Field names are rigid and match {@code RunSummaryView} in the OpenAPI
 * contract.</p>
 */
public final class RunSummaryView {

    private final String runId;
    private final String status;
    private final Instant createdAt;

    public RunSummaryView(String runId, String status, Instant createdAt) {
        this.runId = Objects.requireNonNull(runId, "runId");
        this.status = Objects.requireNonNull(status, "status");
        this.createdAt = Objects.requireNonNull(createdAt, "createdAt");
    }

    public String getRunId() {
        return runId;
    }

    public String getStatus() {
        return status;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
