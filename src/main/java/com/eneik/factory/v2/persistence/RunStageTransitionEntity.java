package com.eneik.factory.v2.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;

/**
 * One durable stage transition of a run: which stage, what outcome, how long.
 *
 * <p>The unique constraint on (run_id, stage, attempt) is the database-level
 * guard against a completed stage being recorded twice.</p>
 */
@Entity
@Table(name = "run_stage_transition")
public class RunStageTransitionEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id", nullable = false)
    private Long id;

    @Column(name = "run_id", nullable = false, length = 64)
    private String runId;

    @Column(name = "stage", nullable = false, length = 64)
    private String stage;

    @Column(name = "attempt", nullable = false)
    private int attempt;

    @Column(name = "outcome", nullable = false, length = 32)
    private String outcome;

    @Column(name = "duration_ms", nullable = false)
    private long durationMs;

    @Column(name = "recorded_at", nullable = false)
    private Instant recordedAt;

    protected RunStageTransitionEntity() {
    }

    public RunStageTransitionEntity(String runId, String stage, int attempt,
                                    String outcome, long durationMs, Instant recordedAt) {
        this.runId = runId;
        this.stage = stage;
        this.attempt = attempt;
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

    public int getAttempt() {
        return attempt;
    }

    public String getOutcome() {
        return outcome;
    }

    public long getDurationMs() {
        return durationMs;
    }

    public Instant getRecordedAt() {
        return recordedAt;
    }
}
