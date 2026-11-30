package com.eneik.factory.orchestration;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * Outcome of executing one stage, including the full attempt history.
 */
public final class StageResult {

    private final String stageId;
    private final boolean success;
    private final List<StageAttempt> attempts;
    private final String failureReason;

    private StageResult(String stageId, boolean success, List<StageAttempt> attempts, String failureReason) {
        this.stageId = Objects.requireNonNull(stageId, "stageId");
        this.success = success;
        this.attempts = Collections.unmodifiableList(new ArrayList<>(attempts));
        this.failureReason = failureReason;
    }

    public static StageResult succeeded(String stageId, List<StageAttempt> attempts) {
        return new StageResult(stageId, true, attempts, null);
    }

    public static StageResult failed(String stageId, List<StageAttempt> attempts, String failureReason) {
        return new StageResult(stageId, false, attempts, Objects.requireNonNull(failureReason, "failureReason"));
    }

    public String stageId() {
        return stageId;
    }

    public boolean isSuccess() {
        return success;
    }

    public List<StageAttempt> attempts() {
        return attempts;
    }

    public int attemptCount() {
        return attempts.size();
    }

    public String failureReason() {
        return failureReason;
    }
}
