package com.eneik.ontology.registry;

/**
 * Machine-readable ingestion failure.
 *
 * <p>The message names only a code or a file offset. It must never contain a
 * real name, because the failure path is logged and surfaced in CI output.
 */
public final class OntologyIngestionException extends RuntimeException {

    private final String errorCode;
    private final String subject;

    public OntologyIngestionException(String errorCode, String subject, String detail) {
        super(errorCode + " at " + subject + ": " + detail);
        this.errorCode = errorCode;
        this.subject = subject;
    }

    public String errorCode() {
        return errorCode;
    }

    public String subject() {
        return subject;
    }
}
