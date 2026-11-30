package com.eneik.factory.retrieval;

/**
 * Raised when an unauthenticated caller attempts to read retrieval run data.
 *
 * <p>Thrown by the access guard before any repository or service call, so no run
 * data is read for a denied request.
 */
public class RetrievalInspectionAccessDeniedException extends RuntimeException {

    public RetrievalInspectionAccessDeniedException() {
        super("access denied: authentication required for retrieval inspection");
    }
}
