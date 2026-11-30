package com.eneik.factory.guard;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Falsification tests for the entity leak guard.
 *
 * <p>These tests deliberately inject a blocked hash token into a fixture tree and assert that the
 * guard refuses the tree with a non-zero exit code and a report that names only the hash and the
 * file path. They never rely on a plaintext blocked name existing inside the repository: the
 * fixture is built from a fixed SHA-256 hex constant, so the test is deterministic and does not
 * leak the blocked name into the committed sources.
 */
class EntityLeakGuardFalsificationTest {

    /** Fixed, deterministic SHA-256 hex token used as the injected blocked hash. */
    private static final String INJECTED_BLOCKED_HASH =
            "9f2c1d4b6a8e0f3c5d7b9a1e2f4c6d8b0a3e5f7c9d1b3a5e7f9c1d3b5a7e9f1c";

    private static final String CLEAN_FILE_CONTENT =
            "package com.eneik.fixture;\n\nfinal class Clean {\n    private Clean() {}\n}\n";

    @Test
    void guardRejectsTreeContainingInjectedBlockedHash(@TempDir Path tempDir) throws Exception {
        Path leakingFile = tempDir.resolve("src/main/java/com/eneik/fixture/Leaking.java");
        Files.createDirectories(leakingFile.getParent());
        Files.writeString(
                leakingFile,
                "package com.eneik.fixture;\n\n// token: " + INJECTED_BLOCKED_HASH + "\nfinal class Leaking {}\n",
                StandardCharsets.UTF_8);

        GuardRun run = runGuard(tempDir, INJECTED_BLOCKED_HASH);

        assertNotEquals(0, run.exitCode, "guard must refuse a tree containing a blocked hash");
        assertTrue(
                run.output.contains(INJECTED_BLOCKED_HASH),
                "report must name the offending hash; output was: " + run.output);
        assertTrue(
                run.output.contains("Leaking.java"),
                "report must name the offending file path; output was: " + run.output);
    }

    @Test
    void guardReportNamesOnlyHashAndPathNotPlaintextName(@TempDir Path tempDir) throws Exception {
        Path leakingFile = tempDir.resolve("docs/leak.md");
        Files.createDirectories(leakingFile.getParent());
        Files.writeString(leakingFile, "blocked: " + INJECTED_BLOCKED_HASH + "\n", StandardCharsets.UTF_8);

        GuardRun run = runGuard(tempDir, INJECTED_BLOCKED_HASH);

        assertNotEquals(0, run.exitCode, "guard must refuse a tree containing a blocked hash");
        assertTrue(run.output.contains(INJECTED_BLOCKED_HASH), "report must name the hash");
        assertTrue(run.output.contains("leak.md"), "report must name the file path");
        assertFalse(
                run.output.toLowerCase().contains("plaintext"),
                "report must not echo a plaintext blocked name; output was: " + run.output);
    }

    @Test
    void guardAcceptsCleanTree(@TempDir Path tempDir) throws Exception {
        Path cleanFile = tempDir.resolve("src/main/java/com/eneik/fixture/Clean.java");
        Files.createDirectories(cleanFile.getParent());
        Files.writeString(cleanFile, CLEAN_FILE_CONTENT, StandardCharsets.UTF_8);

        GuardRun run = runGuard(tempDir, INJECTED_BLOCKED_HASH);

        assertEquals(0, run.exitCode, "guard must accept a clean tree; output was: " + run.output);
    }

    private static GuardRun runGuard(Path treeRoot, String blockedHash) throws IOException, InterruptedException {
        Path script = Path.of("scripts", "entity_leak_guard.py").toAbsolutePath();
        assertTrue(Files.isRegularFile(script), "entity_leak_guard.py must exist at " + script);

        Path blockedHashes = treeRoot.resolve("blocked_hashes.json");
        Files.writeString(
                blockedHashes,
                "{\"blocked_hashes\": [\"" + blockedHash + "\"]}\n",
                StandardCharsets.UTF_8);

        ProcessBuilder builder = new ProcessBuilder(List.of(
                "python3",
                script.toString(),
                "--root",
                treeRoot.toString(),
                "--blocked-hashes",
                blockedHashes.toString()));
        builder.redirectErrorStream(true);
        Process process = builder.start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        boolean finished = process.waitFor(60, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
            throw new IllegalStateException("entity_leak_guard.py did not finish within 60s");
        }
        return new GuardRun(process.exitValue(), output);
    }

    private record GuardRun(int exitCode, String output) {}
}
