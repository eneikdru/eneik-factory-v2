package com.eneik.factory.retrieval;

/**
 * Raised when retrieval telemetry cannot be persisted or read.
 */
public class RetrievalTelemetryException extends RuntimeException {

    public RetrievalTelemetryException(String message, Throwable cause) {
        super(message, cause);
    }
}
