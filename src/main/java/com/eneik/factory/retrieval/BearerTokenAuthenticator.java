package com.eneik.factory.retrieval;

import java.util.Objects;

/**
 * Accepts a single configured bearer token. Constant-time comparison avoids
 * leaking token length or prefix through timing.
 */
public final class BearerTokenAuthenticator implements Authenticator {

    private static final String PREFIX = "Bearer ";

    private final byte[] expectedToken;

    public BearerTokenAuthenticator(String expectedToken) {
        this.expectedToken = Objects.requireNonNull(expectedToken, "expectedToken").getBytes(java.nio.charset.StandardCharsets.UTF_8);
    }

    @Override
    public boolean isAuthenticated(String authorizationHeader) {
        if (authorizationHeader == null || !authorizationHeader.startsWith(PREFIX)) {
            return false;
        }
        byte[] presented = authorizationHeader.substring(PREFIX.length())
                .getBytes(java.nio.charset.StandardCharsets.UTF_8);
        return java.security.MessageDigest.isEqual(expectedToken, presented);
    }
}
