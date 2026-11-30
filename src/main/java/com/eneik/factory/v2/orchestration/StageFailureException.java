package com.eneik.factory.v2.orchestration;

/**
 * Raised by a {@link Stage} when a single attempt fails.
 */
public class StageFailureException extends Exception {

    public StageFailureException(String message) {
        super(message);
    }

    public StageFailureException(String message, Throwable cause) {
        super(message, cause);
    }
}
