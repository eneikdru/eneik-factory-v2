package com.eneik.inspector;

import com.eneik.factory.retrieval.RetrievalRunNotFoundException;
import com.eneik.factory.retrieval.RetrievalRunSummary;
import com.eneik.factory.retrieval.RetrievalSelection;
import com.eneik.factory.retrieval.RetrievalTelemetryRepository;
import java.time.Instant;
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
 * Read-only inspection of a retrieval run: its ranked slots with effective
 * weights and the tie-break rule that produced the ranking, plus a bounded run
 * history so the operator UI can compare weighted and unweighted outcomes.
 *
 * <p>This controller owns no schema and performs no weight computation; it is a
 * thin projection over {@link RetrievalTelemetryRepository}.
 */
@RestController
@RequestMapping(path = "/api/inspector/retrieval", produces = MediaType.APPLICATION_JSON_VALUE)
public class RetrievalInspectionController {

    private static final int DEFAULT_HISTORY_LIMIT = 20;
    private static final int MAX_HISTORY_LIMIT = 200;

    private final RetrievalTelemetryRepository repository;

    public RetrievalInspectionController(RetrievalTelemetryRepository repository) {
        this.repository = repository;
    }

    /**
     * Returns the ranked slots of one run together with the tie-break rule.
     *
     * @throws RetrievalRunNotFoundException when the run id does not exist
     */
    @GetMapping("/runs/{runId}")
    public RunInspectionResponse run(@PathVariable("runId") long runId) {
        String tieBreak = repository.findTieBreakByRunId(runId);
        List<RetrievalSelection> selections = repository.findSelectionsByRunId(runId);
        return new RunInspectionResponse(runId, tieBreak, selections);
    }

    /**
     * Returns the most recent runs, newest first, capped at {@code limit}.
     */
    @GetMapping("/runs")
    public HistoryResponse history(
            @RequestParam(name = "limit", defaultValue = "" + DEFAULT_HISTORY_LIMIT) int limit) {
        int bounded = Math.min(Math.max(limit, 1), MAX_HISTORY_LIMIT);
        return new HistoryResponse(repository.findRecentRuns(bounded));
    }

    @ExceptionHandler(RetrievalRunNotFoundException.class)
    @ResponseStatus(HttpStatus.NOT_FOUND)
    public ErrorResponse notFound(RetrievalRunNotFoundException e) {
        return new ErrorResponse("RUN_NOT_FOUND", e.getMessage());
    }

    /** Envelope for one run's ranked slots. */
    public record RunInspectionResponse(
            long runId, String tieBreak, List<RetrievalSelection> slots) {
    }

    /** Envelope for the run history. */
    public record HistoryResponse(List<RetrievalRunSummary> runs) {
    }

    /** Contract-conformant error body. */
    public record ErrorResponse(String code, String message) {
    }
}
