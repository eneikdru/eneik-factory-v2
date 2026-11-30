package com.eneik.factory.run;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;

/**
 * A single orchestration run. The row is the authoritative record of where a
 * run currently stands; stage history lives in {@link StageTransition}.
 */
@Entity
@Table(name = "run")
public class Run {

    @Id
    @Column(name = "id", nullable = false, length = 64)
    private String id;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 32)
    private RunStatus status;

    @Column(name = "current_stage", length = 64)
    private String currentStage;

    @Column(name = "last_heartbeat", nullable = false)
    private Instant lastHeartbeat;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Column(name = "failure_reason", length = 512)
    private String failureReason;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    protected Run() {
        // for JPA
    }

    public Run(String id, Instant now) {
        this.id = id;
        this.status = RunStatus.RUNNING;
        this.lastHeartbeat = now;
        this.createdAt = now;
        this.updatedAt = now;
    }

    public String getId() {
        return id;
    }

    public RunStatus getStatus() {
        return status;
    }

    public String getCurrentStage() {
        return currentStage;
    }

    public Instant getLastHeartbeat() {
        return lastHeartbeat;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public String getFailureReason() {
        return failureReason;
    }

    public long getVersion() {
        return version;
    }

    public boolean isTerminal() {
        return status == RunStatus.COMPLETED || status == RunStatus.FAILED;
    }

    void markStage(String stage, Instant now) {
        this.currentStage = stage;
        this.lastHeartbeat = now;
        this.updatedAt = now;
    }

    void markCompleted(Instant now) {
        this.status = RunStatus.COMPLETED;
        this.updatedAt = now;
    }

    void markFailed(String reason, Instant now) {
        this.status = RunStatus.FAILED;
        this.failureReason = reason;
        this.updatedAt = now;
    }
}
