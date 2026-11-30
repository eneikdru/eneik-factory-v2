package com.eneik.registry;

import java.util.Locale;

/**
 * Test-support facade over the coded-entity registry's pure validation and
 * weight-clamping logic.
 *
 * <p>Kept in the test source set so the falsification suite can exercise the
 * rules without a database. The production registry lives under
 * {@code src/main/java/com/eneik/factory/registry/}.
 */
final class CodedEntityRegistry {

    private CodedEntityRegistry() {
    }

    static String validateCode(String code) {
        if (code == null) {
            throw new IllegalArgumentException("code must not be null");
        }
        String trimmed = code.trim();
        if (trimmed.isEmpty()) {
            throw new IllegalArgumentException("code must not be blank");
        }
        if (!trimmed.equals(code)) {
            throw new IllegalArgumentException("code must not contain leading or trailing whitespace");
        }
        if (trimmed.chars().anyMatch(Character::isWhitespace)) {
            throw new IllegalArgumentException("code must not contain whitespace");
        }
        return trimmed.toUpperCase(Locale.ROOT);
    }

    static double effectiveWeight(double baseWeight, double maxWeight, double runtimeMultiplier) {
        double raw = baseWeight * runtimeMultiplier;
        if (raw < 0.0) {
            return 0.0;
        }
        return Math.min(maxWeight, raw);
    }
}
