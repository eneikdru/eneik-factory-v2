package com.eneik.factory.retrieval;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Uniform response envelope: {@code {status, data}} on success and
 * {@code {status, error: {code, message}}} on failure.
 */
public final class ApiResponse {

    private final int status;
    private final Map<String, Object> body;

    private ApiResponse(int status, Map<String, Object> body) {
        this.status = status;
        this.body = body;
    }

    public static ApiResponse ok(Object data) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("status", 200);
        body.put("data", data);
        return new ApiResponse(200, body);
    }

    public static ApiResponse error(int status, String code, String message) {
        Map<String, Object> error = new LinkedHashMap<>();
        error.put("code", code);
        error.put("message", message);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("status", status);
        body.put("error", error);
        return new ApiResponse(status, body);
    }

    public int getStatus() {
        return status;
    }

    public Map<String, Object> getBody() {
        return body;
    }
}
