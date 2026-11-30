package com.eneik.ontology;

/** Raised when the ontology registry violates a structural invariant. */
public class OntologyValidationException extends RuntimeException {

    public OntologyValidationException(String message) {
        super(message);
    }
}
