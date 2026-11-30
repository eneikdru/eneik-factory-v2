package com.eneik.factory.retrieval;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

@Entity
@Table(name = "retrieval_run")
public class RetrievalRun {

    public enum Status {
        COMPLETED,
        DEGRADED
    }

    @Id
    @Column(name = "run_id", nullable = false, length = 64)
    private String runId;

    @Column(name = "query_text", length = 2048)
    private String queryText;

    @Column(name = "status", nullable = false, length = 16)
    private String status;

    @Column(name = "degraded_reason", length = 512)
    private String degradedReason;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected RetrievalRun() {
    }

    public RetrievalRun(String runId, String queryText, Instant createdAt) {
        this.runId = runId;
        this.queryText = queryText;
        this.createdAt = createdAt;
        this.status = Status.COMPLETED.name();
    }

    public String getRunId() {
        return runId;
    }

    public String getQueryText() {
        return queryText;
    }

    public Status getStatus() {
        return Status.valueOf(status);
    }

    public String getDegradedReason() {
        return degradedReason;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public void markDegraded(String reason) {
        this.status = Status.DEGRADED.name();
        this.degradedReason = reason;
    }
}
