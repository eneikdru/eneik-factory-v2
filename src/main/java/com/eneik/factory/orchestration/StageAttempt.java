package com.eneik.factory.orchestration;

import java.util.Objects;

/**
 * Immutable record of one executed attempt of one stage.
 *
 * <p>Attempt numbers are 1-based and strictly increasing per stage, so a run's history is a
 * total order that can be replayed without consulting any clock.
 */
public final class StageAttempt {

    private final String stageId;
    private final int attemptNumber;
    private final StageOutcome outcome;
    private final String detail;

    public StageAttempt(String stageId, int attemptNumber, StageOutcome outcome, String detail) {
        this.stageId = Objects.requireNonNull(stageId, "stageId");
        this.outcome = Objects.requireNonNull(outcome, "outcome");
        if (attemptNumber < 1) {
            throw new IllegalArgumentException("attemptNumber must be >= 1, was " + attemptNumber);
        }
        this.attemptNumber = attemptNumber;
        this.detail = detail == null ? "" : detail;
    }

    public String stageId() {
        return stageId;
    }

    public int attemptNumber() {
        return attemptNumber;
    }

    public StageOutcome outcome() {
        return outcome;
    }

    public String detail() {
        return detail;
    }

    @Override
    public String toString() {
        return "StageAttempt{" + stageId + " #" + attemptNumber + " " + outcome + "}";
    }
}
