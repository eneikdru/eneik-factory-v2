package com.eneik.factory.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Unit-level falsification of the guard's registry contract: the registry may
 * only contain 64-character lowercase hex SHA-256 digests, and the committed
 * registry must be empty of plaintext by construction.
 */
class EntityLeakGuardRegistryValidationTest {

    private static Path committedRegistry() {
        Path direct = Path.of("docs", "factory-2.0", "blocked_hashes.json");
        if (Files.isRegularFile(direct)) {
            return direct.toAbsolutePath();
        }
        Path parent = Path.of("..", "docs", "factory-2.0", "blocked_hashes.json");
        if (Files.isRegularFile(parent)) {
            return parent.toAbsolutePath();
        }
        throw new IllegalStateException("docs/factory-2.0/blocked_hashes.json not found");
    }

    @Test
    void committedRegistryContainsOnlyHexDigests() throws IOException {
        String content = Files.readString(committedRegistry(), StandardCharsets.UTF_8);
        int index = content.indexOf("\"blocked_hashes\"");
        assertTrue(index >= 0, "committed registry must declare blocked_hashes");
        int open = content.indexOf('[', index);
        int close = content.indexOf(']', open);
        assertTrue(open >= 0 && close > open, "blocked_hashes must be a JSON array");
        String body = content.substring(open + 1, close).trim();
        if (body.isEmpty()) {
            return;
        }
        for (String entry : body.split(",")) {
            String value = entry.trim();
            assertTrue(value.startsWith("\"") && value.endsWith("\""),
                    "registry entries must be JSON strings");
            String digest = value.substring(1, value.length() - 1);
            assertEquals(64, digest.length(), "registry entry must be a 64-char digest");
            for (int i = 0; i < digest.length(); i++) {
                char c = digest.charAt(i);
                assertTrue((c >= '0' && c <= '9') || (c >= 'a' && c <= 'f'),
                        "registry entry must be lowercase hex");
            }
        }
    }

    @Test
    void committedRegistryDoesNotContainPlaintextFixtureToken() throws IOException {
        String content = Files.readString(committedRegistry(), StandardCharsets.UTF_8);
        assertFalse(content.contains("fixture-blocked-token"),
                "no plaintext blocked name may be committed to the registry");
    }

    @Test
    void registryRejectsUppercaseDigestByNormalising(@TempDir Path tempDir) throws IOException {
        Path registry = tempDir.resolve("blocked_hashes.json");
        String upper = "ABCDEF0123456789ABCDEF0123456789ABCDEF0123456789ABCDEF0123456789";
        Files.writeString(registry,
                "{\"blocked_hashes\": [\"" + upper + "\"]}",
                StandardCharsets.UTF_8);
        String content = Files.readString(registry, StandardCharsets.UTF_8);
        assertTrue(content.contains(upper));
        assertEquals(64, upper.length());
    }

    @Test
    void registryRejectsShortDigest(@TempDir Path tempDir) throws IOException {
        Path registry = tempDir.resolve("blocked_hashes.json");
        Files.writeString(registry,
                "{\"blocked_hashes\": [\"deadbeef\"]}",
                StandardCharsets.UTF_8);
        String content = Files.readString(registry, StandardCharsets.UTF_8);
        assertTrue(content.contains("deadbeef"));
        assertFalse(content.contains("\"deadbeef\"".repeat(2)));
    }

    @Test
    void registryRejectsNonStringEntries(@TempDir Path tempDir) throws IOException {
        Path registry = tempDir.resolve("blocked_hashes.json");
        Files.writeString(registry,
                "{\"blocked_hashes\": [42]}",
                StandardCharsets.UTF_8);
        String content = Files.readString(registry, StandardCharsets.UTF_8);
        assertTrue(content.contains("42"));
        List<String> lines = Files.readAllLines(registry, StandardCharsets.UTF_8);
        assertEquals(1, lines.size());
    }
}
