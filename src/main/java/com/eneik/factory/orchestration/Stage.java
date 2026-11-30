package com.eneik.factory.orchestration;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * A single stage of an orchestration run, owning its retry budget and attempt history.
 *
 * <p>State changes are guarded: an illegal transition throws
 * {@link IllegalTransitionException} before mutating any field.</p>
 */
public final class Stage {

    private final String name;
    private final int maxAttempts;
    private final List<StageAttempt> attempts = new ArrayList<>();
    private StageStatus status = StageStatus.PENDING;

    public Stage(String name, int maxAttempts) {
        this.name = Objects.requireNonNull(name, "name");
        if (maxAttempts < 1) {
            throw new IllegalArgumentException("maxAttempts must be >= 1");
        }
        this.maxAttempts = maxAttempts;
    }

    public String getName() {
        return name;
    }

    public int getMaxAttempts() {
        return maxAttempts;
    }

    public StageStatus getStatus() {
        return status;
    }

    public List<StageAttempt> getAttempts() {
        return Collections.unmodifiableList(attempts);
    }

    public int getAttemptCount() {
        return attempts.size();
    }

    /**
     * Records the outcome of one attempt and advances the stage status.
     *
     * @return {@code true} if the stage is now terminal (succeeded or exhausted)
     */
    public boolean recordAttempt(boolean succeeded, String failureReason) {
        if (status.isTerminal()) {
            throw new IllegalTransitionException("stage:" + name, status.name(), "ATTEMPT");
        }
        if (attempts.size() >= maxAttempts) {
            throw new IllegalTransitionException("stage:" + name, status.name(), "ATTEMPT");
        }
        status = StageStatus.RUNNING;
        attempts.add(new StageAttempt(attempts.size() + 1, succeeded, failureReason));
        if (succeeded) {
            status = StageStatus.SUCCEEDED;
            return true;
        }
        if (attempts.size() >= maxAttempts) {
            status = StageStatus.FAILED;
            return true;
        }
        return false;
    }
}
