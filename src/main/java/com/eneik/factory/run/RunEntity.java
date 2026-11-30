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

/** Durable run record: the authoritative source for resume and stall detection. */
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

    @Column(name = "last_success_stage", length = 128)
    private String lastSuccessStage;

    @Column(name = "heartbeat_at")
    private Instant heartbeatAt;

    @Column(name = "stall_timeout_secs", nullable = false)
    private int stallTimeoutSeconds = 900;

    @Column(name = "failure_reason", length = 512)
    private String failureReason;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    protected RunEntity() {
    }

    public RunEntity(UUID id, Instant now) {
        this.id = id;
        this.status = RunStatus.PENDING;
        this.createdAt = now;
        this.updatedAt = now;
    }

    public UUID getId() {
        return id;
    }

    public RunStatus getStatus() {
        return status;
    }

    public String getCurrentStage() {
        return currentStage;
    }

    public String getLastSuccessStage() {
        return lastSuccessStage;
    }

    public Instant getHeartbeatAt() {
        return heartbeatAt;
    }

    public int getStallTimeoutSeconds() {
        return stallTimeoutSeconds;
    }

    public String getFailureReason() {
        return failureReason;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public long getVersion() {
        return version;
    }

    public void setStallTimeoutSeconds(int stallTimeoutSeconds) {
        this.stallTimeoutSeconds = stallTimeoutSeconds;
    }
}
