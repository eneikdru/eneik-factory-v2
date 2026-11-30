package com.eneik.factory.retrieval;

/**
 * Single point of application for the retrieval-inspection access rule.
 *
 * <p>Every inspection entry point calls {@link #requireAuthenticated(boolean)}
 * before touching the data source, so the "deny before read" invariant is
 * enforced in exactly one place rather than duplicated per endpoint.
 */
public final class RetrievalInspectionGuard {

    private RetrievalInspectionGuard() {
    }

    /**
     * Refuses the request when the caller is not authenticated.
     *
     * @param authenticated whether the caller presented valid credentials
     * @throws RetrievalInspectionAccessDeniedException when not authenticated
     */
    public static void requireAuthenticated(boolean authenticated) {
        if (!authenticated) {
            throw new RetrievalInspectionAccessDeniedException();
        }
    }
}
