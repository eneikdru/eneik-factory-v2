package com.eneik.factory.retrieval;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.PrintWriter;
import java.io.StringWriter;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

/**
 * Verifies the auth guard denies unauthenticated callers before any run data
 * is read, and allows authenticated callers through.
 */
class RetrievalInspectionAuthGuardTest {

    private final RetrievalInspectionAuthGuard guard = new RetrievalInspectionAuthGuard();

    @Test
    void deniesUnauthenticatedCaller() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        MockHttpServletResponse response = new MockHttpServletResponse();

        boolean allowed = guard.preHandle(request, response, new Object());

        assertFalse(allowed);
        assertTrue(response.getStatus() == 401);
    }

    @Test
    void allowsBearerTokenCaller() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("Authorization", "Bearer test-token");
        MockHttpServletResponse response = new MockHttpServletResponse();

        assertTrue(guard.preHandle(request, response, new Object()));
    }
}
