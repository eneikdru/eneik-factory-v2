package com.eneik.factory.retrieval;

import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Read-only retrieval inspection API for the operator UI.
 *
 * <p>Exposes a run's ranked slots (with weights and tie-break description) and a
 * bounded run history. No persistence and no schema ownership live here.</p>
 */
@RestController
@RequestMapping(path = "/api/retrieval", produces = MediaType.APPLICATION_JSON_VALUE)
public class RetrievalInspectionController {

    private final RetrievalInspectionService service;

    public RetrievalInspectionController(RetrievalInspectionService service) {
        this.service = service;
    }

    @GetMapping("/runs/{runId}")
    public RetrievalRunView run(@PathVariable("runId") long runId) {
        return service.inspect(runId);
    }

    @GetMapping("/runs")
    public HistoryResponse history(@RequestParam(name = "limit", defaultValue = "20") int limit) {
        List<RetrievalRunSummary> runs = service.history(limit);
        return new HistoryResponse(runs);
    }

    @ExceptionHandler(RetrievalRunNotFoundException.class)
    public ResponseEntity<ErrorResponse> notFound(RetrievalRunNotFoundException e) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(new ErrorResponse("RETRIEVAL_RUN_NOT_FOUND", e.getMessage()));
    }

    /** Envelope for the history payload. */
    public record HistoryResponse(List<RetrievalRunSummary> runs) {
    }

    /** Contract-conformant error body. */
    public record ErrorResponse(String code, String message) {
    }
}
