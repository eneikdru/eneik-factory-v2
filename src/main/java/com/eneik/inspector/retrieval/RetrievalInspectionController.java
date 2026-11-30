package com.eneik.inspector.retrieval;

import java.util.List;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Read-only retrieval inspection endpoints for the operator UI.
 */
@RestController
@RequestMapping("/api/runs")
public class RetrievalInspectionController {

    private final RetrievalInspectionService service;

    public RetrievalInspectionController(RetrievalInspectionService service) {
        this.service = service;
    }

    @GetMapping("/{runId}/retrieval")
    public RetrievalRunView getRunRetrieval(@PathVariable String runId) {
        return service.getRun(runId);
    }

    @GetMapping("/retrieval/history")
    public List<RetrievalRunView> getRetrievalHistory(@RequestParam(name = "limit", defaultValue = "20") int limit) {
        return service.getHistory(limit);
    }
}
