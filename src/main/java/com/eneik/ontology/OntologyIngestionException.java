package com.eneik.ontology;

/**
 * Machine-readable ingestion failure.
 *
 * <p>The message names only a code or a file offset. It must never contain a
 * real entity name, because the whole point of the coded registry is that real
 * names do not travel through the ingestion path.
 */
public class OntologyIngestionException extends RuntimeException {

    public enum Reason {
        MISSING_CODE,
        DUPLICATE_CODE,
        INVALID_CODE,
        INVALID_SLOT,
        FREE_TEXT_IN_CODED_FIELD,
        MALFORMED_ENTRY
    }

    private final Reason reason;
    private final String locator;

    public OntologyIngestionException(Reason reason, String locator) {
        super(reason.name() + " at " + locator);
        this.reason = reason;
        this.locator = locator;
    }

    public Reason reason() {
        return reason;
    }

    public String locator() {
        return locator;
    }
}
