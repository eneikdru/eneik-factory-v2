package com.eneik.factory.retrieval;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Read-only retrieval inspection API.
 *
 * <ul>
 *   <li>{@code GET /api/runs/{runId}/retrieval} - ranked slots for one run.</li>
 *   <li>{@code GET /api/runs/retrieval/history} - recent runs, bounded by {@code limit}.</li>
 * </ul>
 */
@RestController
@RequestMapping("/api/runs")
public class RetrievalInspectionController {

    /** Upper bound for the history page size; larger requests are clamped, never rejected. */
    public static final int MAX_HISTORY_LIMIT = 100;

    private final RunRetrievalReadModel readModel;

    public RetrievalInspectionController(RunRetrievalReadModel readModel) {
        this.readModel = readModel;
    }

    @GetMapping("/{runId}/retrieval")
    public ResponseEntity<RunRetrievalView> retrieval(@PathVariable String runId) {
        Optional<RunRetrievalView> view = readModel.find(runId);
        return view.map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.status(HttpStatus.NOT_FOUND).build());
    }

    @GetMapping("/retrieval/history")
    public ResponseEntity<List<RunRetrievalView>> history(
            @RequestParam(name = "limit", defaultValue = "20") int limit) {
        int effectiveLimit = Math.max(0, Math.min(limit, MAX_HISTORY_LIMIT));
        List<String> runIds = readModel.knownRunIds();
        List<RunRetrievalView> page = new ArrayList<>();
        for (String runId : runIds) {
            if (page.size() >= effectiveLimit) {
                break;
            }
            readModel.find(runId).ifPresent(page::add);
        }
        return ResponseEntity.ok(page);
    }
}
