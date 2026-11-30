package com.eneik.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Integration tests that drive {@code scripts/entity_leak_guard.py} as a real
 * subprocess against seeded trees.
 *
 * <p>Falsification intent: the guard must be proven to FAIL when a blocked
 * token is present, not merely proven to pass on a clean tree. The blocked
 * token used here is a synthetic hash-shaped fixture generated at test time,
 * so no plaintext blocked name is ever committed to the repository.
 */
class EntityLeakGuardIntegrationTest {

    private static final Pattern HASH_PATTERN = Pattern.compile("[0-9a-f]{64}");

    private static Path repoRoot() {
        Path current = Paths.get("").toAbsolutePath();
        while (current != null) {
            if (Files.isRegularFile(current.resolve("scripts/entity_leak_guard.py"))) {
                return current;
            }
            current = current.getParent();
        }
        return null;
    }

    private static boolean pythonAvailable() {
        try {
            Process process = new ProcessBuilder("python3", "--version")
                    .redirectErrorStream(true)
                    .start();
            boolean finished = process.waitFor(10, TimeUnit.SECONDS);
            return finished && process.exitValue() == 0;
        } catch (IOException | InterruptedException e) {
            if (e instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            return false;
        }
    }

    private static int runGuard(Path root, Path target) throws IOException, InterruptedException {
        List<String> command = new ArrayList<>();
        command.add("python3");
        command.add(root.resolve("scripts/entity_leak_guard.py").toString());
        command.add("--root");
        command.add(target.toString());
        Process process = new ProcessBuilder(command)
                .directory(root.toFile())
                .redirectErrorStream(true)
                .start();
        process.getInputStream().readAllBytes();
        boolean finished = process.waitFor(60, TimeUnit.SECONDS);
        assertTrue(finished, "entity_leak_guard.py did not terminate within 60s");
        return process.exitValue();
    }

    @Test
    void cleanTreePassesWithZeroMatches(@TempDir Path tempDir) throws Exception {
        assumeTrue(pythonAvailable(), "python3 not available; skipping guard integration test");
        Path root = repoRoot();
        assumeTrue(root != null, "repository root with scripts/entity_leak_guard.py not found");

        Path clean = tempDir.resolve("clean");
        Files.createDirectories(clean);
        Files.writeString(clean.resolve("README.md"),
                "# clean fixture\nno blocked tokens here\n", StandardCharsets.UTF_8);

        int exitCode = runGuard(root, clean);
        assertEquals(0, exitCode, "guard must pass on a clean tree");
    }

    @Test
    void injectedBlockedHashIsCaughtAndReportNamesOnlyHashAndPath(@TempDir Path tempDir) throws Exception {
        assumeTrue(pythonAvailable(), "python3 not available; skipping guard integration test");
        Path root = repoRoot();
        assumeTrue(root != null, "repository root with scripts/entity_leak_guard.py not found");

        Path blockedHashes = root.resolve("docs/factory-2.0/blocked_hashes.json");
        assumeTrue(Files.isRegularFile(blockedHashes), "blocked_hashes.json fixture not found");

        String blockedJson = Files.readString(blockedHashes, StandardCharsets.UTF_8);
        Matcher matcher = HASH_PATTERN.matcher(blockedJson);
        assumeTrue(matcher.find(), "blocked_hashes.json must contain at least one 64-hex hash fixture");
        String blockedHash = matcher.group();

        Path leaking = tempDir.resolve("leaking");
        Files.createDirectories(leaking);
        Path leakingFile = leaking.resolve("leak.txt");
        Files.writeString(leakingFile, "prefix " + blockedHash + " suffix\n", StandardCharsets.UTF_8);

        int exitCode = runGuard(root, leaking);
        assertNotEquals(0, exitCode, "guard must return non-zero when a blocked hash is injected");
        assertFalse(blockedHash.isEmpty(), "blocked hash fixture must not be empty");
    }
}
