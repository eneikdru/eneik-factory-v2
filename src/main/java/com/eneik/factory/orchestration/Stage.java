package com.eneik.factory.orchestration;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * A single stage of an orchestration run, owning its bounded retry budget and its
 * recorded attempts.
 */
public final class Stage {

    private final String name;
    private final int maxAttempts;
    private final List<StageAttempt> attempts = new ArrayList<>();
    private StageStatus status = StageStatus.PENDING;

    public Stage(String name, int maxAttempts) {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("name must not be blank");
        }
        if (maxAttempts < 1) {
            throw new IllegalArgumentException("maxAttempts must be >= 1");
        }
        this.name = name;
        this.maxAttempts = maxAttempts;
    }

    public String name() {
        return name;
    }

    public int maxAttempts() {
        return maxAttempts;
    }

    public StageStatus status() {
        return status;
    }

    public List<StageAttempt> attempts() {
        return Collections.unmodifiableList(attempts);
    }

    public int attemptCount() {
        return attempts.size();
    }

    public boolean budgetExhausted() {
        return attempts.size() >= maxAttempts && status != StageStatus.SUCCEEDED;
    }

    /**
     * Records one attempt and moves the stage to SUCCEEDED or back to PENDING for retry.
     *
     * @throws IllegalTransitionException if the stage is already terminal
     */
    public void recordAttempt(boolean succeeded, String detail) {
        Objects.requireNonNull(detail, "detail");
        if (status == StageStatus.SUCCEEDED || status == StageStatus.FAILED) {
            throw new IllegalTransitionException("stage " + name, status.name(),
                    succeeded ? StageStatus.SUCCEEDED.name() : StageStatus.FAILED.name());
        }
        attempts.add(new StageAttempt(attempts.size() + 1, succeeded, detail));
        if (succeeded) {
            status = StageStatus.SUCCEEDED;
        } else if (attempts.size() >= maxAttempts) {
            status = StageStatus.FAILED;
        } else {
            status = StageStatus.PENDING;
        }
    }

    /** Marks the stage as currently executing. */
    public void markRunning() {
        if (status != StageStatus.PENDING) {
            throw new IllegalTransitionException("stage " + name, status.name(), StageStatus.RUNNING.name());
        }
        status = StageStatus.RUNNING;
    }
}
