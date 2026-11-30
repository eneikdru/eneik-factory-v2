package com.example.weights;

import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Read-only API backing the weight inspector UI.
 */
@RestController
@RequestMapping("/api")
public class WeightInspectorController {

    private final WeightService weightService;

    public WeightInspectorController(WeightService weightService) {
        this.weightService = weightService;
    }

    @GetMapping("/weights")
    public Map<String, List<TierDto>> getWeights() {
        return Map.of("tiers", weightService.getTiers());
    }
}
