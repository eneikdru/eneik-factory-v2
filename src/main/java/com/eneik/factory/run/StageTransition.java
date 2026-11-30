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
 * One durable record of a stage transition for a run. Written in the same
 * transaction as the run's last-completed-stage update so that resume,
 * diagnosis and stall detection all read from one authoritative history.
 */
@Entity
@Table(name = "stage_transition")
public class StageTransition {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "run_id", nullable = false, updatable = false)
    private UUID runId;

    @Column(name = "stage", nullable = false, length = 128, updatable = false)
    private String stage;

    @Enumerated(EnumType.STRING)
    @Column(name = "outcome", nullable = false, length = 32, updatable = false)
    private StageOutcome outcome;

    @Column(name = "duration_millis", nullable = false, updatable = false)
    private long durationMillis;

    @Column(name = "recorded_at", nullable = false, updatable = false)
    private Instant recordedAt;

    protected StageTransition() {
        // for JPA
    }

    public StageTransition(UUID id, UUID runId, String stage, StageOutcome outcome,
                           long durationMillis, Instant recordedAt) {
        this.id = id;
        this.runId = runId;
        this.stage = stage;
        this.outcome = outcome;
        this.durationMillis = durationMillis;
        this.recordedAt = recordedAt;
    }

    public UUID getId() {
        return id;
    }

    public UUID getRunId() {
        return runId;
    }

    public String getStage() {
        return stage;
    }

    public StageOutcome getOutcome() {
        return outcome;
    }

    public long getDurationMillis() {
        return durationMillis;
    }

    public Instant getRecordedAt() {
        return recordedAt;
    }
}
