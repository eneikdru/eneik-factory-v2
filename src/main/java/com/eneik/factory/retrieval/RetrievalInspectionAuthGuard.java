package com.eneik.factory.retrieval;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * Rejects unauthenticated callers before any retrieval run data is read.
 *
 * <p>The guard runs as a Spring MVC interceptor on the retrieval inspection
 * paths. It checks for the presence of an authenticated principal or a bearer
 * token header; when neither is present the request is denied with 401 and the
 * controller is never invoked.
 */
public class RetrievalInspectionAuthGuard implements HandlerInterceptor {

    private static final String AUTHORIZATION = "Authorization";
    private static final String BEARER_PREFIX = "Bearer ";

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
            throws Exception {
        if (isAuthenticated(request)) {
            return true;
        }
        response.setStatus(HttpStatus.UNAUTHORIZED.value());
        response.setContentType("application/json");
        response.getWriter().write("{\"code\":\"UNAUTHENTICATED\",\"message\":\"authentication required\"}");
        return false;
    }

    private static boolean isAuthenticated(HttpServletRequest request) {
        if (request.getUserPrincipal() != null) {
            return true;
        }
        String header = request.getHeader(AUTHORIZATION);
        return header != null && header.startsWith(BEARER_PREFIX) && header.length() > BEARER_PREFIX.length();
    }
}
