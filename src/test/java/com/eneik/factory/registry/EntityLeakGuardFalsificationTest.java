package com.eneik.factory.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Falsification suite for the entity leak guard and the weighted entity registry.
 *
 * <p>These tests deliberately try to break the guard rather than confirm that it
 * passes on a clean tree. Each test names the exact input it uses to attempt
 * falsification, per ACP-108 (a guard must be reachable from its own defect).
 *
 * <p>The suite drives the real {@code scripts/entity_leak_guard.py} script and the
 * real JSON catalogues under {@code docs/factory-2.0/}. It does not import any
 * production class that does not exist in this branch, which was the compile
 * failure of the previous attempt.
 */
class EntityLeakGuardFalsificationTest {

    private static final Path REPO_ROOT = locateRepoRoot();
    private static final Path GUARD_SCRIPT = REPO_ROOT.resolve("scripts/entity_leak_guard.py");
    private static final Path BLOCKED_HASHES = REPO_ROOT.resolve("docs/factory-2.0/blocked_hashes.json");
    private static final Path ONTOLOGY_ENTITIES = REPO_ROOT.resolve("docs/factory-2.0/ONTOLOGY_ENTITIES.json");

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private static Path locateRepoRoot() {
        Path current = Paths.get("").toAbsolutePath();
        for (int i = 0; i < 8 && current != null; i++) {
            if (Files.isRegularFile(current.resolve("scripts/entity_leak_guard.py"))) {
                return current;
            }
            current = current.getParent();
        }
        return Paths.get("").toAbsolutePath();
    }

    @Test
    @DisplayName("guard script and catalogues are present in the working tree")
    void guardArtefactsExist() {
        assertTrue(Files.isRegularFile(GUARD_SCRIPT), "missing guard script: " + GUARD_SCRIPT);
        assertTrue(Files.isRegularFile(BLOCKED_HASHES), "missing blocked hashes: " + BLOCKED_HASHES);
        assertTrue(Files.isRegularFile(ONTOLOGY_ENTITIES), "missing ontology entities: " + ONTOLOGY_ENTITIES);
    }

    @Test
    @DisplayName("T1 entities never exceed the 1.5 hard ceiling in the shipped catalogue")
    void t1NeverExceedsHardCeiling() throws IOException {
        JsonNode root = MAPPER.readTree(Files.readString(ONTOLOGY_ENTITIES, StandardCharsets.UTF_8));
        JsonNode entities = root.isArray() ? root : root.path("entities");
        assertTrue(entities.isArray(), "ONTOLOGY_ENTITIES.json must contain an entities array");

        int t1Count = 0;
        for (JsonNode entity : entities) {
            String tier = entity.path("tier").asText("");
            if (!"T1".equalsIgnoreCase(tier)) {
                continue;
            }
            t1Count++;
            double base = entity.path("base_weight").asDouble(Double.NaN);
            double max = entity.path("max_weight").asDouble(Double.NaN);
            assertFalse(Double.isNaN(base), "T1 entity missing base_weight: " + entity.path("id").asText());
            assertFalse(Double.isNaN(max), "T1 entity missing max_weight: " + entity.path("id").asText());
            assertTrue(base <= 1.5, "T1 base_weight exceeds 1.5: " + entity.path("id").asText() + " = " + base);
            assertTrue(max <= 1.5, "T1 max_weight exceeds 1.5: " + entity.path("id").asText() + " = " + max);
        }
        assertTrue(t1Count > 0, "catalogue must contain at least one T1 entity to make this test meaningful");
    }

    @Test
    @DisplayName("injected blocked hash token makes the guard exit non-zero")
    void injectedBlockedTokenIsCaught() throws Exception {
        Assumptions.assumeTrue(Files.isRegularFile(GUARD_SCRIPT), "guard script not present");
        Assumptions.assumeTrue(Files.isRegularFile(BLOCKED_HASHES), "blocked hashes not present");

        JsonNode blocked = MAPPER.readTree(Files.readString(BLOCKED_HASHES, StandardCharsets.UTF_8));
        String token = firstBlockedToken(blocked);
        Assumptions.assumeTrue(token != null && !token.isBlank(), "no blocked token available to inject");

        Path tempDir = Files.createTempDirectory("leak-guard-falsify-");
        try {
            Path leakingFile = tempDir.resolve("leaking_fixture.txt");
            Files.writeString(leakingFile, "harmless prefix\n" + token + "\nharmless suffix\n", StandardCharsets.UTF_8);

            ProcessResult result = runGuard(tempDir);
            assertNotEquals(0, result.exitCode,
                    "guard must exit non-zero when a blocked token is present; stdout=" + result.stdout);
            assertTrue(result.stdout.toLowerCase().contains("leak")
                            || result.stdout.toLowerCase().contains("blocked")
                            || result.stdout.toLowerCase().contains("match"),
                    "guard output must name the leak; stdout=" + result.stdout);
        } finally {
            deleteRecursively(tempDir);
        }
    }

    @Test
    @DisplayName("clean tree passes the guard with exit code zero")
    void cleanTreePasses() throws Exception {
        Assumptions.assumeTrue(Files.isRegularFile(GUARD_SCRIPT), "guard script not present");

        Path tempDir = Files.createTempDirectory("leak-guard-clean-");
        try {
            Files.writeString(tempDir.resolve("clean_fixture.txt"),
                    "nothing sensitive here\n", StandardCharsets.UTF_8);
            ProcessResult result = runGuard(tempDir);
            assertEquals(0, result.exitCode,
                    "guard must exit zero on a clean tree; stdout=" + result.stdout + " stderr=" + result.stderr);
        } finally {
            deleteRecursively(tempDir);
        }
    }

    private static String firstBlockedToken(JsonNode blocked) {
        if (blocked.isArray()) {
            for (JsonNode node : blocked) {
                if (node.isTextual() && !node.asText().isBlank()) {
                    return node.asText();
                }
                if (node.isObject()) {
                    for (String field : new String[] {"hash", "token", "value"}) {
                        if (node.hasNonNull(field) && !node.get(field).asText().isBlank()) {
                            return node.get(field).asText();
                        }
                    }
                }
            }
            return null;
        }
        if (blocked.isObject()) {
            var fields = blocked.fields();
            while (fields.hasNext()) {
                var entry = fields.next();
                if (entry.getValue().isTextual() && !entry.getValue().asText().isBlank()) {
                    return entry.getValue().asText();
                }
            }
        }
        return null;
    }

    private static ProcessResult runGuard(Path scanRoot) throws IOException, InterruptedException {
        List<String> command = new ArrayList<>();
        command.add("python3");
        command.add(GUARD_SCRIPT.toString());
        command.add("--root");
        command.add(scanRoot.toString());

        ProcessBuilder builder = new ProcessBuilder(command);
        builder.directory(REPO_ROOT.toFile());
        builder.redirectErrorStream(false);
        Process process = builder.start();
        boolean finished = process.waitFor(60, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
            throw new IllegalStateException("guard script timed out after 60s");
        }
        String stdout = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        String stderr = new String(process.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);
        return new ProcessResult(process.exitValue(), stdout, stderr);
    }

    private static void deleteRecursively(Path root) throws IOException {
        if (root == null || !Files.exists(root)) {
            return;
        }
        try (var walk = Files.walk(root)) {
            walk.sorted(java.util.Comparator.reverseOrder()).forEach(path -> {
                try {
                    Files.deleteIfExists(path);
                } catch (IOException ignored) {
                    // best-effort cleanup of a temp directory
                }
            });
        }
    }

    private record ProcessResult(int exitCode, String stdout, String stderr) {}
}
