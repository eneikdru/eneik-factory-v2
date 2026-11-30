package com.eneik.factory.runs;

/** Raised when a run-history write cannot be applied consistently. */
public class RunHistoryException extends RuntimeException {

    public RunHistoryException(String message) {
        super(message);
    }

    public RunHistoryException(String message, Throwable cause) {
        super(message, cause);
    }
}
