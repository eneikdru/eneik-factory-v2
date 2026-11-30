package com.eneik.production.ontology;

/** Raised when the ontology configuration is internally inconsistent. */
public class OntologyConfigException extends RuntimeException {

    public OntologyConfigException(String message) {
        super(message);
    }

    public OntologyConfigException(String message, Throwable cause) {
        super(message, cause);
    }
}
