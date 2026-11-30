package com.eneik.factory.weights;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Minimal response envelope for the weight read model.
 */
public final class WeightResponse {

    private final int status;
    private final Map<String, Object> body;

    private WeightResponse(int status, Map<String, Object> body) {
        this.status = status;
        this.body = body;
    }

    public static WeightResponse ok(Map<String, Object> body) {
        return new WeightResponse(200, body);
    }

    public static WeightResponse badRequest(String code, String message) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("error", code);
        body.put("message", message);
        return new WeightResponse(400, body);
    }

    public int status() {
        return status;
    }

    public Map<String, Object> body() {
        return body;
    }
}
