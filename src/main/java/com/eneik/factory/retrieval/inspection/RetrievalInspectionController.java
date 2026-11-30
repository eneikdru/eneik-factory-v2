package com.eneik.factory.retrieval.inspection;

import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Read-only HTTP boundary for retrieval inspection. */
@RestController
@RequestMapping("/api/runs")
public class RetrievalInspectionController {

    private final RetrievalInspectionService service;

    public RetrievalInspectionController(RetrievalInspectionService service) {
        this.service = service;
    }

    @GetMapping("/{runId}/retrieval")
    public RetrievalInspectionView inspect(@PathVariable String runId) {
        return service.inspect(runId);
    }

    @GetMapping
    public List<RunSummaryView> history(@RequestParam(name = "limit", defaultValue = "20") int limit) {
        return service.history(limit);
    }

    @ExceptionHandler(UnknownRunException.class)
    public ResponseEntity<Map<String, String>> handleUnknownRun(UnknownRunException ex) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(Map.of("error", "run_not_found", "runId", ex.getRunId()));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, String>> handleBadRequest(IllegalArgumentException ex) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(Map.of("error", "invalid_request", "message", String.valueOf(ex.getMessage())));
    }
}
