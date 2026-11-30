package com.example.registry;

import java.util.Map;

/** Coded entity record: code, owning slot, and coded metadata only. */
public record EntityRecord(String code, String slot, Map<String, String> metadata) {
}
