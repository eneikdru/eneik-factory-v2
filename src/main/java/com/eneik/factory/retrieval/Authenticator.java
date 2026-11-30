package com.eneik.factory.retrieval;

/**
 * Minimal authentication port for this slice. The controller calls this before
 * touching the repository, so an unauthenticated caller never causes a run
 * lookup.
 */
public interface Authenticator {

    /**
     * @param authorizationHeader raw value of the Authorization header, may be null
     * @return true when the caller is authenticated
     */
    boolean isAuthenticated(String authorizationHeader);
}
