package com.eneik.factory.retrieval;

/**
 * Raised when retrieval telemetry cannot be persisted or read back.
 */
public class RetrievalTelemetryException extends RuntimeException {

    public RetrievalTelemetryException(String message) {
        super(message);
    }

    public RetrievalTelemetryException(String message, Throwable cause) {
        super(message, cause);
    }
}
