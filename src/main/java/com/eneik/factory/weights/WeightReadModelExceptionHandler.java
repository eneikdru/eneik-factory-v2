package com.eneik.factory.weights;

import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * Maps weight read model exceptions to the contract-conformant error envelope
 * {@code {code, message}} defined in {@code docs/api/effective-weights.openapi.yaml}.
 *
 * <p>An unknown tier is a malformed request, not a server fault, so it maps to
 * 400 with code {@code unknown_tier}. A missing entity maps to 404 with code
 * {@code entity_not_found}.</p>
 */
@RestControllerAdvice(assignableTypes = WeightReadModelController.class)
public class WeightReadModelExceptionHandler {

    @ExceptionHandler(UnknownTierException.class)
    public ResponseEntity<Map<String, Object>> handleUnknownTier(UnknownTierException error) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("code", "unknown_tier");
        body.put("message", "Unknown tier '" + error.requestedTier()
                + "'; expected one of T1, T2, T3.");
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .contentType(MediaType.APPLICATION_JSON)
                .body(body);
    }

    @ExceptionHandler(EntityNotFoundException.class)
    public ResponseEntity<Map<String, Object>> handleEntityNotFound(EntityNotFoundException error) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("code", "entity_not_found");
        body.put("message", error.getMessage());
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .contentType(MediaType.APPLICATION_JSON)
                .body(body);
    }
}
