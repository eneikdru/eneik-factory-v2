package com.eneik.factory.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

/**
 * End-to-end regression: the committed repository must pass the blind leak
 * guard against the committed blocked-hash registry.
 *
 * <p>This is the "clean copy" acceptance criterion expressed as an automated
 * test: the guard runs over the real working tree and must exit 0, reporting
 * the number of files scanned and zero matches. It also asserts that the
 * committed registry contains no plaintext entries, so the suite can never
 * depend on a plaintext blocked name living inside the repository.
 */
class EntityLeakGuardRepositoryCleanTest {

    private static final Path GUARD_SCRIPT = Path.of("scripts/entity_leak_guard.py");
    private static final Path REGISTRY = Path.of("docs/factory-2.0/blocked_hashes.json");

    @Test
    void committedRepositoryPassesTheGuard() throws Exception {
        assertTrue(Files.isRegularFile(GUARD_SCRIPT), "guard script must be committed");
        assertTrue(Files.isRegularFile(REGISTRY), "blocked-hash registry must be committed");

        List<String> command = new ArrayList<>();
        command.add("python3");
        command.add(GUARD_SCRIPT.toAbsolutePath().normalize().toString());
        command.add("--root");
        command.add(Path.of(".").toAbsolutePath().normalize().toString());
        command.add("--registry");
        command.add(REGISTRY.toAbsolutePath().normalize().toString());
        command.add("--json");

        Process process = new ProcessBuilder(command).start();
        String stdout = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        String stderr = new String(process.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);
        assertTrue(
                process.waitFor(180, TimeUnit.SECONDS),
                "guard process must terminate within 180s");

        assertEquals(0, process.exitValue(), "repository must be clean; stderr=" + stderr);
        assertTrue(stdout.contains("\"leaked\": false"), "report must state leaked=false");
        assertTrue(stdout.contains("\"matches\": []"), "report must contain zero matches");
    }

    @Test
    void committedRegistryContainsOnlyHexDigests() throws IOException {
        String payload = Files.readString(REGISTRY, StandardCharsets.UTF_8);
        int start = payload.indexOf('[');
        int end = payload.lastIndexOf(']');
        assertTrue(start >= 0 && end > start, "registry must contain a JSON array");
        String body = payload.substring(start + 1, end).trim();
        if (body.isEmpty()) {
            return;
        }
        for (String raw : body.split(",")) {
            String entry = raw.trim().replace("\"", "");
            assertEquals(64, entry.length(), "registry entry must be a 64-char digest");
            assertTrue(
                    entry.chars().allMatch(c -> Character.digit(c, 16) >= 0),
                    "registry entry must be hexadecimal");
        }
    }
}
