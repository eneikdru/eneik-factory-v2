package com.example.registry;

import java.util.Map;

/** Coded entity record. Contains no real-name field by construction. */
public record EntityRecord(
        String code,
        String slot,
        String tier,
        double baseWeight,
        double maxWeight,
        Map<String, String> metadata) {
}
