package com.eneik.ontology;

/**
 * Raised when the ontology base content violates a structural invariant.
 */
public class OntologyValidationException extends RuntimeException {

    public OntologyValidationException(String message) {
        super(message);
    }
}
