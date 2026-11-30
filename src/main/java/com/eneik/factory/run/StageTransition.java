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

/**
 * One durable record of a stage completing within a run.
 *
 * <p>The unique constraint on (run_id, stage) makes a repeated write of the
 * same completed stage impossible at the storage layer, which is what lets a
 * crashed run resume without re-executing a stage that already succeeded.</p>
 */
@Entity
@Table(name = "stage_transition")
public class StageTransition {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id", nullable = false)
    private Long id;

    @Column(name = "run_id", nullable = false, length = 64)
    private String runId;

    @Column(name = "stage", nullable = false, length = 64)
    private String stage;

    @Enumerated(EnumType.STRING)
    @Column(name = "outcome", nullable = false, length = 32)
    private StageOutcome outcome;

    @Column(name = "duration_ms", nullable = false)
    private long durationMs;

    @Column(name = "recorded_at", nullable = false)
    private Instant recordedAt;

    protected StageTransition() {
        // for JPA
    }

    public StageTransition(String runId, String stage, StageOutcome outcome, long durationMs, Instant recordedAt) {
        if (durationMs < 0) {
            throw new IllegalArgumentException("durationMs must be non-negative");
        }
        this.runId = runId;
        this.stage = stage;
        this.outcome = outcome;
        this.durationMs = durationMs;
        this.recordedAt = recordedAt;
    }

    public Long getId() {
        return id;
    }

    public String getRunId() {
        return runId;
    }

    public String getStage() {
        return stage;
    }

    public StageOutcome getOutcome() {
        return outcome;
    }

    public long getDurationMs() {
        return durationMs;
    }

    public Instant getRecordedAt() {
        return recordedAt;
    }
}
