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
 * Immutable record of a single stage transition within a run.
 *
 * <p>Each row captures run id, stage name, outcome and duration so that
 * resume, diagnosis and stall detection all read from one authoritative
 * history. Rows are append-only; the unique constraint on
 * {@code (run_id, sequence)} makes a duplicate write for the same slot
 * fail loudly instead of silently duplicating history.</p>
 */
@Entity
@Table(name = "stage_transition")
public class StageTransitionEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "run_id", nullable = false, updatable = false)
    private UUID runId;

    @Column(name = "sequence", nullable = false, updatable = false)
    private long sequence;

    @Column(name = "stage", nullable = false, length = 128, updatable = false)
    private String stage;

    @Enumerated(EnumType.STRING)
    @Column(name = "outcome", nullable = false, length = 32, updatable = false)
    private StageOutcome outcome;

    @Column(name = "duration_millis", nullable = false, updatable = false)
    private long durationMillis;

    @Column(name = "recorded_at", nullable = false, updatable = false)
    private Instant recordedAt;

    protected StageTransitionEntity() {
    }

    public StageTransitionEntity(UUID id, UUID runId, long sequence, String stage,
                                 StageOutcome outcome, long durationMillis, Instant recordedAt) {
        this.id = id;
        this.runId = runId;
        this.sequence = sequence;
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

    public long getSequence() {
        return sequence;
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
