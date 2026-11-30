package com.eneik.factory.run;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/**
 * A single run of the production pipeline. The row carries the last
 * successfully completed stage so that a reload after a crash can resume
 * from it, plus the last heartbeat used by the stall detector.
 */
@Entity
@Table(name = "run")
public class Run {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 32)
    private RunStatus status;

    @Column(name = "last_completed_stage", length = 128)
    private String lastCompletedStage;

    @Column(name = "last_heartbeat_at", nullable = false)
    private Instant lastHeartbeatAt;

    @Column(name = "failure_reason", length = 512)
    private String failureReason;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected Run() {
        // for JPA
    }

    public Run(UUID id, Instant createdAt) {
        this.id = id;
        this.status = RunStatus.RUNNING;
        this.lastHeartbeatAt = createdAt;
        this.createdAt = createdAt;
    }

    public UUID getId() {
        return id;
    }

    public RunStatus getStatus() {
        return status;
    }

    public String getLastCompletedStage() {
        return lastCompletedStage;
    }

    public Instant getLastHeartbeatAt() {
        return lastHeartbeatAt;
    }

    public String getFailureReason() {
        return failureReason;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    void applyStageCompletion(String stage, Instant at) {
        this.lastCompletedStage = stage;
        this.lastHeartbeatAt = at;
    }

    void applyHeartbeat(Instant at) {
        this.lastHeartbeatAt = at;
    }

    void applyTerminal(RunStatus terminalStatus, String reason) {
        this.status = terminalStatus;
        this.failureReason = reason;
    }
}
