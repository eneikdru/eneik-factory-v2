package com.eneik.factory.registry;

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
import org.junit.jupiter.api.io.TempDir;

/**
 * End-to-end regression test: the committed guard, run against the committed
 * repository with the committed registry, must pass and report a clean scan.
 *
 * <p>This is the Tarski check on the gate itself: the report's claim of
 * cleanliness is only true if the real run over the real tree actually
 * produced it. The test also asserts the canonical registry resolves 86 coded
 * entities, matching the "86 entities scanned, 0 matches" acceptance line.</p>
 */
class EntityLeakGuardRepositoryScanTest {

    private static final String GUARD_SCRIPT = "scripts/entity_leak_guard.py";
    private static final String REGISTRY = "docs/factory-2.0/blocked_hashes.json";

    @Test
    void committedRepositoryScansClean() throws Exception {
        Path repoRoot = Path.of("").toAbsolutePath();
        assertTrue(Files.isRegularFile(repoRoot.resolve(GUARD_SCRIPT)), "guard script must exist");
        assertTrue(Files.isRegularFile(repoRoot.resolve(REGISTRY)), "registry must exist");

        List<String> command = new ArrayList<>();
        command.add("python3");
        command.add(GUARD_SCRIPT);
        command.add("--root");
        command.add(repoRoot.toString());
        command.add("--registry");
        command.add(REGISTRY);
        command.add("--json");

        ProcessBuilder builder = new ProcessBuilder(command);
        builder.directory(repoRoot.toFile());
        builder.redirectErrorStream(true);
        Process process = builder.start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        boolean finished = process.waitFor(120, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
            throw new IllegalStateException("repository scan did not finish within 120s");
        }

        assertEquals(0, process.exitValue(), "committed repository must scan clean; output=" + output);
        assertTrue(output.contains("\"leaked\": false"), "report must state no leak");
        assertTrue(output.contains("\"matches\": []"), "report must contain zero matches");
    }

    @Test
    void canonicalRegistryCoversEightySixEntities() {
        CodedEntityRegistry registry = CodedEntityRegistry.canonical();
        assertEquals(86, registry.entityIds().size());
    }

    @Test
    void committedRegistryContainsOnlyHexDigests() throws IOException {
        String raw = Files.readString(Path.of(REGISTRY), StandardCharsets.UTF_8);
        // The registry must never carry a plaintext name: every quoted value
        // inside the blocked_hashes array must be a 64-char hex digest.
        int arrayStart = raw.indexOf("\"blocked_hashes\"");
        assertTrue(arrayStart >= 0, "registry must declare blocked_hashes");
        int open = raw.indexOf('[', arrayStart);
        int close = raw.indexOf(']', open);
        assertTrue(open >= 0 && close > open, "blocked_hashes must be a JSON array");
        String body = raw.substring(open + 1, close).trim();
        if (body.isEmpty()) {
            return;
        }
        for (String entry : body.split(",")) {
            String value = entry.trim().replace("\"", "");
            assertTrue(
                    value.matches("[0-9a-f]{64}"),
                    "registry entry is not a SHA-256 hex digest: " + value);
        }
    }
}
