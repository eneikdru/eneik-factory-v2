package com.eneik.factory.retrieval;

import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Read-only retrieval inspection API for the operator UI.
 *
 * <p>Exposes a run's ranked slots (with effective weights and the tie-break
 * description) and a bounded run history. Authentication is enforced by the
 * request guard before this controller is reached, so no run data is read for
 * an unauthenticated caller.
 */
@RestController
@RequestMapping(path = "/api/retrieval/runs", produces = MediaType.APPLICATION_JSON_VALUE)
public class RetrievalInspectionController {

    private final RetrievalInspectionService service;

    public RetrievalInspectionController(RetrievalInspectionService service) {
        this.service = service;
    }

    @GetMapping("/{runId}")
    public RetrievalRunInspection inspect(@PathVariable("runId") long runId) {
        return service.inspect(runId);
    }

    @GetMapping
    public HistoryResponse history(@RequestParam(name = "limit", defaultValue = "50") int limit) {
        List<RetrievalRunSummary> runs = service.history(limit);
        return new HistoryResponse(runs);
    }

    @ExceptionHandler(RetrievalRunNotFoundException.class)
    @ResponseStatus(HttpStatus.NOT_FOUND)
    public ErrorResponse notFound(RetrievalRunNotFoundException e) {
        return new ErrorResponse("RUN_NOT_FOUND", e.getMessage());
    }

    /** Envelope for the run history payload. */
    public record HistoryResponse(List<RetrievalRunSummary> runs) {
    }

    /** Contract-conformant error body. */
    public record ErrorResponse(String code, String message) {
    }
}
