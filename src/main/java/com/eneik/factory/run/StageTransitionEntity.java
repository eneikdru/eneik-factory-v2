package com.eneik.factory.run;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/** One durable record of a stage completing (or failing) within a run. */
@Entity
@Table(name = "stage_transition")
public class StageTransitionEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id", nullable = false, updatable = false)
    private Long id;

    @Column(name = "run_id", nullable = false, updatable = false)
    private UUID runId;

    @Column(name = "stage", nullable = false, length = 128)
    private String stage;

    @Enumerated(EnumType.STRING)
    @Column(name = "outcome", nullable = false, length = 32)
    private StageOutcome outcome;

    @Column(name = "duration_millis", nullable = false)
    private long durationMillis;

    @Column(name = "sequence_no", nullable = false)
    private int sequenceNumber;

    @Column(name = "recorded_at", nullable = false)
    private Instant recordedAt;

    protected StageTransitionEntity() {
    }

    public StageTransitionEntity(UUID runId, String stage, StageOutcome outcome,
                                 long durationMillis, int sequenceNumber, Instant recordedAt) {
        this.runId = runId;
        this.stage = stage;
        this.outcome = outcome;
        this.durationMillis = durationMillis;
        this.sequenceNumber = sequenceNumber;
        this.recordedAt = recordedAt;
    }

    public Long getId() {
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

    public int getSequenceNumber() {
        return sequenceNumber;
    }

    public Instant getRecordedAt() {
        return recordedAt;
    }
}
