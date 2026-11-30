package com.eneik.factory.orchestration;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * A single stage within an orchestration run.
 *
 * <p>Holds the stage's lifecycle status and the ordered list of attempts made
 * against it. Mutations are package-private so only the engine can drive the
 * state machine.
 */
public final class Stage {

    private final String name;
    private final int maxAttempts;
    private final List<StageAttempt> attempts = new ArrayList<>();
    private StageStatus status = StageStatus.PENDING;

    public Stage(String name, int maxAttempts) {
        if (name == null || name.isEmpty()) {
            throw new IllegalArgumentException("stage name must not be empty");
        }
        if (maxAttempts < 1) {
            throw new IllegalArgumentException("maxAttempts must be >= 1");
        }
        this.name = name;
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

    void setStatus(StageStatus status) {
        this.status = status;
    }

    void recordAttempt(StageAttempt attempt) {
        attempts.add(attempt);
    }
}
