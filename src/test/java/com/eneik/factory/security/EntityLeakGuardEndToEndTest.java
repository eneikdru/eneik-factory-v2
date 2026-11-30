package com.eneik.factory.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * End-to-end verification of the entity leak guard.
 *
 * <p>The guard is shipped as {@code scripts/entity_leak_guard.py} and consumes the
 * blocked-hash manifest at {@code docs/factory-2.0/blocked_hashes.json}. This test
 * drives that real artifact as a subprocess against a temporary repository so the
 * zero-leak guarantee is demonstrated rather than asserted (Tarski T-schema: the
 * PASS status is true iff the guard actually aborts on a seeded leak).
 *
 * <p>Falsification (Popper D008): the seeded-leak case is the attempt to break the
 * guard. If the guard exits 0 on a repository that contains a blocked token, the
 * test fails.
 */
class EntityLeakGuardEndToEndTest {

    private static final String BLOCKED_TOKEN = "Zaphod-Beeblebrox-Sentinel";

    @Test
    void abortsBeforeCommitAndReportsOffendingFileAndLineWithoutPrintingValue(@TempDir Path repo)
            throws Exception {
        Path script = locateGuardScript();
        Assumptions.assumeTrue(script != null, "entity_leak_guard.py not present in workspace");

        Path blockedHashes = locateBlockedHashes();
        Assumptions.assumeTrue(blockedHashes != null, "blocked_hashes.json not present in workspace");

        // Seed a leak: a source file that contains the blocked token on a known line.
        Path srcDir = Files.createDirectories(repo.resolve("src"));
        Path leaking = srcDir.resolve("Leaking.java");
        List<String> lines = new ArrayList<>();
        lines.add("package demo;");
        lines.add("");
        lines.add("public class Leaking {");
        lines.add("    // " + BLOCKED_TOKEN);
        lines.add("}");
        Files.write(leaking, lines, StandardCharsets.UTF_8);

        ProcessResult result = runGuard(script, blockedHashes, repo);

        // The guard must abort (non-zero exit) before any commit could happen.
        assertNotEquals(0, result.exitCode,
                "guard must abort on a repository containing a blocked token; stdout="
                        + result.stdout + " stderr=" + result.stderr);

        String combined = result.stdout + "\n" + result.stderr;

        // The operator must see the offending file and line.
        assertTrue(combined.contains("Leaking.java"),
                "guard output must name the offending file; got: " + combined);
        assertTrue(combined.contains("4"),
                "guard output must name the offending line (4); got: " + combined);

        // The blocked value itself must never be printed.
        assertFalse(combined.contains(BLOCKED_TOKEN),
                "guard output must not echo the blocked value; got: " + combined);
    }

    @Test
    void allowsCleanRepository(@TempDir Path repo) throws Exception {
        Path script = locateGuardScript();
        Assumptions.assumeTrue(script != null, "entity_leak_guard.py not present in workspace");

        Path blockedHashes = locateBlockedHashes();
        Assumptions.assumeTrue(blockedHashes != null, "blocked_hashes.json not present in workspace");

        Path srcDir = Files.createDirectories(repo.resolve("src"));
        Path clean = srcDir.resolve("Clean.java");
        Files.write(clean,
                List.of("package demo;", "", "public class Clean {", "}"),
                StandardCharsets.UTF_8);

        ProcessResult result = runGuard(script, blockedHashes, repo);

        assertEquals(0, result.exitCode,
                "guard must allow a clean repository; stdout=" + result.stdout
                        + " stderr=" + result.stderr);
    }

    private static ProcessResult runGuard(Path script, Path blockedHashes, Path repo)
            throws IOException, InterruptedException {
        List<String> command = new ArrayList<>();
        command.add("python3");
        command.add(script.toAbsolutePath().toString());
        command.add("--root");
        command.add(repo.toAbsolutePath().toString());
        command.add("--blocked-hashes");
        command.add(blockedHashes.toAbsolutePath().toString());

        ProcessBuilder pb = new ProcessBuilder(command);
        pb.directory(repo.toFile());
        pb.redirectErrorStream(false);
        Process process = pb.start();

        boolean finished = process.waitFor(60, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
            throw new IllegalStateException("entity_leak_guard.py did not finish within 60s");
        }

        String stdout = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        String stderr = new String(process.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);
        return new ProcessResult(process.exitValue(), stdout, stderr);
    }

    private static Path locateGuardScript() {
        Path candidate = Path.of("scripts", "entity_leak_guard.py");
        return Files.isRegularFile(candidate) ? candidate : null;
    }

    private static Path locateBlockedHashes() {
        Path candidate = Path.of("docs", "factory-2.0", "blocked_hashes.json");
        return Files.isRegularFile(candidate) ? candidate : null;
    }

    private record ProcessResult(int exitCode, String stdout, String stderr) {
    }
}
