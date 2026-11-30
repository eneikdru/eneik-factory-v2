package com.eneik.inspector;

import com.eneik.factory.retrieval.RetrievalSelectionRepository;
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
 * <p>Every handler first checks authentication, then reads data. An unauthenticated caller is
 * rejected before any repository call, so no run data is ever loaded for them.</p>
 */
@RestController
@RequestMapping("/api/inspector/retrieval")
public class RetrievalInspectionController {

    /** Deterministic ordering rule surfaced to the operator UI. */
    static final String TIE_BREAK_DESCRIPTION =
            "effectiveWeight DESC, then tier rank (T3 > T2 > T1), then entityCode ASC";

    static final int DEFAULT_HISTORY_LIMIT = 20;
    static final int MAX_HISTORY_LIMIT = 100;

    private final RetrievalSelectionRepository repository;

    public RetrievalInspectionController(RetrievalSelectionRepository repository) {
        this.repository = repository;
    }

    @GetMapping("/runs/{runId}")
    public ResponseEntity<?> getRun(@PathVariable String runId,
                                    @RequestParam(name = "authenticated", defaultValue = "false")
                                    boolean authenticated) {
        if (!authenticated) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(new ErrorBody("UNAUTHENTICATED", "Authentication required"));
        }
        Optional<List<RankedSlotView>> slots = repository.findRankedSlots(runId);
        if (slots.isEmpty()) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .body(new ErrorBody("RUN_NOT_FOUND", "No retrieval run with id " + runId));
        }
        return ResponseEntity.ok(new RetrievalInspectionResponse(runId, TIE_BREAK_DESCRIPTION, slots.get()));
    }

    @GetMapping("/runs")
    public ResponseEntity<?> listRuns(@RequestParam(name = "limit", defaultValue = "20") int limit,
                                      @RequestParam(name = "authenticated", defaultValue = "false")
                                      boolean authenticated) {
        if (!authenticated) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(new ErrorBody("UNAUTHENTICATED", "Authentication required"));
        }
        int clamped = clampLimit(limit);
        List<RetrievalRunSummary> runs = repository.findRecentRuns(clamped);
        return ResponseEntity.ok(runs);
    }

    static int clampLimit(int limit) {
        if (limit <= 0) {
            return DEFAULT_HISTORY_LIMIT;
        }
        return Math.min(limit, MAX_HISTORY_LIMIT);
    }

    /** Minimal error envelope for contract-conformant 4xx responses. */
    public static final class ErrorBody {
        private final String code;
        private final String message;

        public ErrorBody(String code, String message) {
            this.code = code;
            this.message = message;
        }

        public String getCode() {
            return code;
        }

        public String getMessage() {
            return message;
        }
    }
}
