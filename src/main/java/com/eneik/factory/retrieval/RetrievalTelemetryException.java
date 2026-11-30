package com.eneik.factory.retrieval;

/** Raised when a retrieval decision cannot be persisted. */
public class RetrievalTelemetryException extends RuntimeException {

    public RetrievalTelemetryException(String message, Throwable cause) {
        super(message, cause);
    }
}
