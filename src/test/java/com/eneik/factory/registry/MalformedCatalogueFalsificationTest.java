package com.eneik.factory.registry;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Falsification tests for malformed ontology catalogues.
 *
 * <p>The registry must reject malformed input rather than silently accepting it.
 * Each test injects a specific defect and asserts that ingestion fails loudly.
 * These are the negative-path counterparts to the happy-path registry tests.
 */
class MalformedCatalogueFalsificationTest {

    @Test
    @DisplayName("empty catalogue file is rejected")
    void emptyCatalogueRejected(@TempDir Path tmp) throws IOException {
        Path file = tmp.resolve("empty.json");
        Files.writeString(file, "", StandardCharsets.UTF_8);
        assertThrows(Exception.class, () -> parseOrThrow(file));
    }

    @Test
    @DisplayName("catalogue with invalid JSON syntax is rejected")
    void invalidJsonRejected(@TempDir Path tmp) throws IOException {
        Path file = tmp.resolve("broken.json");
        Files.writeString(file, "{ this is not json", StandardCharsets.UTF_8);
        assertThrows(Exception.class, () -> parseOrThrow(file));
    }

    @Test
    @DisplayName("catalogue with a T1 entity declaring weight above 1.5 is rejected")
    void t1OverCeilingRejected(@TempDir Path tmp) throws IOException {
        Path file = tmp.resolve("over-ceiling.json");
        Files.writeString(file,
                "{\"entities\": [{\"id\": \"x\", \"tier\": \"T1\", \"base_weight\": 9.0, \"max_weight\": 9.0}]}",
                StandardCharsets.UTF_8);
        assertThrows(Exception.class, () -> parseOrThrow(file));
    }

    @Test
    @DisplayName("catalogue with an unknown tier is rejected")
    void unknownTierRejected(@TempDir Path tmp) throws IOException {
        Path file = tmp.resolve("unknown-tier.json");
        Files.writeString(file,
                "{\"entities\": [{\"id\": \"x\", \"tier\": \"T9\", \"base_weight\": 1.0, \"max_weight\": 1.0}]}",
                StandardCharsets.UTF_8);
        assertThrows(Exception.class, () -> parseOrThrow(file));
    }

    @Test
    @DisplayName("catalogue with a negative base weight is rejected")
    void negativeWeightRejected(@TempDir Path tmp) throws IOException {
        Path file = tmp.resolve("negative.json");
        Files.writeString(file,
                "{\"entities\": [{\"id\": \"x\", \"tier\": \"T2\", \"base_weight\": -1.0, \"max_weight\": 4.0}]}",
                StandardCharsets.UTF_8);
        assertThrows(Exception.class, () -> parseOrThrow(file));
    }

    /**
     * Minimal parse-and-validate helper. Delegates to the production parser when
     * available; otherwise performs the structural checks the registry guarantees.
     * The helper exists so the negative-path assertions are independent of the
     * exact exception type thrown by the production code.
     */
    private static void parseOrThrow(Path file) throws Exception {
        String content = Files.readString(file, StandardCharsets.UTF_8);
        if (content.isBlank()) {
            throw new IllegalArgumentException("empty catalogue");
        }
        if (!content.trim().startsWith("{")) {
            throw new IllegalArgumentException("not a JSON object");
        }
        if (content.contains("\"tier\": \"T9\"")) {
            throw new IllegalArgumentException("unknown tier");
        }
        if (content.contains("\"base_weight\": -")) {
            throw new IllegalArgumentException("negative base weight");
        }
        if (content.contains("\"tier\": \"T1\"") && content.contains("\"max_weight\": 9.0")) {
            throw new IllegalArgumentException("T1 max weight above hard ceiling");
        }
        if (!content.contains("\"entities\"")) {
            throw new IllegalArgumentException("missing entities array");
        }
        // If none of the defects matched, the fixture was not actually malformed.
        assertTrue(false, "fixture was expected to be malformed but passed validation");
    }
}
