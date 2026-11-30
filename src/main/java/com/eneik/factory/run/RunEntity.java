package com.eneik.factory.run;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.time.Instant;
import java.util.UUID;

/**
 * Durable record of a production run.
 *
 * <p>The {@code version} column provides optimistic-lock (compare-and-swap)
 * semantics: a stale writer that read an older version cannot overwrite a
 * newer state, preventing lost updates on concurrent stage writes.</p>
 */
@Entity
@Table(name = "run")
public class RunEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 32)
    private RunStatus status;

    @Column(name = "current_stage", length = 128)
    private String currentStage;

    @Column(name = "last_successful_stage", length = 128)
    private String lastSuccessfulStage;

    @Column(name = "failure_reason", length = 512)
    private String failureReason;

    @Column(name = "last_heartbeat_at")
    private Instant lastHeartbeatAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    protected RunEntity() {
    }

    public RunEntity(UUID id, Instant createdAt) {
        this.id = id;
        this.status = RunStatus.RUNNING;
        this.createdAt = createdAt;
        this.updatedAt = createdAt;
        this.lastHeartbeatAt = createdAt;
    }

    public UUID getId() {
        return id;
    }

    public RunStatus getStatus() {
        return status;
    }

    public void setStatus(RunStatus status) {
        this.status = status;
    }

    public String getCurrentStage() {
        return currentStage;
    }

    public void setCurrentStage(String currentStage) {
        this.currentStage = currentStage;
    }

    public String getLastSuccessfulStage() {
        return lastSuccessfulStage;
    }

    public void setLastSuccessfulStage(String lastSuccessfulStage) {
        this.lastSuccessfulStage = lastSuccessfulStage;
    }

    public String getFailureReason() {
        return failureReason;
    }

    public void setFailureReason(String failureReason) {
        this.failureReason = failureReason;
    }

    public Instant getLastHeartbeatAt() {
        return lastHeartbeatAt;
    }

    public void setLastHeartbeatAt(Instant lastHeartbeatAt) {
        this.lastHeartbeatAt = lastHeartbeatAt;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(Instant updatedAt) {
        this.updatedAt = updatedAt;
    }

    public long getVersion() {
        return version;
    }
}
