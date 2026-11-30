package com.eneik.factory.orchestration;

/**
 * One recorded attempt at executing a stage.
 *
 * @param attemptNumber 1-based attempt number
 * @param succeeded     whether this attempt succeeded
 * @param detail        human-readable detail, never {@code null}
 */
public record StageAttempt(int attemptNumber, boolean succeeded, String detail) {

    public StageAttempt {
        if (attemptNumber < 1) {
            throw new IllegalArgumentException("attemptNumber must be >= 1");
        }
        if (detail == null) {
            throw new IllegalArgumentException("detail must not be null");
        }
    }
}
