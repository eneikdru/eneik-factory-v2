package com.eneik.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/**
 * Contract test for the committed blocked-hash registry.
 *
 * <p>Guards the invariant that the registry holds only SHA-256 hex digests and
 * never a plaintext blocked name, so the repository itself never contains a
 * blocked name (Acceptance Criterion 4).
 */
class BlockedHashRegistryContractTest {

    private static final Path REGISTRY = Path.of("docs", "factory-2.0", "blocked_hashes.json");
    private static final Pattern SHA256_HEX = Pattern.compile("[0-9a-f]{64}");

    private static Path repositoryRoot() {
        Path current = Path.of("").toAbsolutePath();
        while (current != null) {
            if (Files.isRegularFile(current.resolve(REGISTRY))) {
                return current;
            }
            current = current.getParent();
        }
        throw new IllegalStateException("could not locate repository root containing " + REGISTRY);
    }

    @Test
    void committedRegistryContainsOnlySha256Digests() throws IOException {
        Path registry = repositoryRoot().resolve(REGISTRY);
        JsonNode root = new ObjectMapper().readTree(Files.readString(registry, StandardCharsets.UTF_8));
        JsonNode entries = root.get("blocked_hashes");
        assertTrue(entries != null && entries.isArray(), "registry must carry a blocked_hashes array");

        for (JsonNode entry : entries) {
            assertTrue(entry.isTextual(), "every registry entry must be a string");
            String value = entry.asText();
            assertTrue(SHA256_HEX.matcher(value).matches(),
                    "every registry entry must be a lowercase SHA-256 hex digest");
        }
    }

    @Test
    void committedRegistryDoesNotLeakPlaintextNames() throws IOException {
        Path registry = repositoryRoot().resolve(REGISTRY);
        String raw = Files.readString(registry, StandardCharsets.UTF_8);
        JsonNode root = new ObjectMapper().readTree(raw);
        JsonNode entries = root.get("blocked_hashes");
        assertEquals(0, entries.size() == 0 ? 0 : countNonDigestEntries(entries),
                "registry must not contain any non-digest entry");
        assertFalse(raw.contains("\"name\""), "registry must not carry a name field");
    }

    private static int countNonDigestEntries(JsonNode entries) {
        int offenders = 0;
        for (JsonNode entry : entries) {
            if (!entry.isTextual() || !SHA256_HEX.matcher(entry.asText()).matches()) {
                offenders++;
            }
        }
        return offenders;
    }
}
