package com.eneik.security;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * End-to-end verification of the entity leak guard operator journey.
 *
 * <p>Runs the real {@code scripts/entity_leak_guard.py} against a temporary
 * fixture repository. The guard is expected to abort (non-zero exit) when a
 * blocked token is present, and to report the offending file and line without
 * echoing the blocked value itself.</p>
 */
class EntityLeakGuardEndToEndTest {

    private static final String BLOCKED_TOKEN = "Zaphod-Beeblebrox-42";

    @Test
    void leakInRepositoryAbortsAndReportsLocationWithoutEchoingValue(@TempDir Path repoRoot) throws Exception {
        Path guardScript = locateGuardScript();
        Path blockedHashes = locateBlockedHashes();

        Path leakedFile = repoRoot.resolve("src/leaky.txt");
        Files.createDirectories(leakedFile.getParent());
        Files.write(leakedFile, ("line one\n" + BLOCKED_TOKEN + "\nline three\n")
                .getBytes(StandardCharsets.UTF_8));

        ProcessResult result = runGuard(guardScript, blockedHashes, repoRoot);

        assertNotEquals(0, result.exitCode,
                "Guard must abort when a blocked token is present. stdout=" + result.stdout);
        assertTrue(result.stdout.contains("src/leaky.txt") || result.stderr.contains("src/leaky.txt"),
                "Guard must name the offending file. stdout=" + result.stdout + " stderr=" + result.stderr);
        assertTrue(result.stdout.contains(":2") || result.stderr.contains(":2"),
                "Guard must name the offending line number. stdout=" + result.stdout + " stderr=" + result.stderr);
        assertFalse(result.stdout.contains(BLOCKED_TOKEN),
                "Guard must not echo the blocked value to stdout");
        assertFalse(result.stderr.contains(BLOCKED_TOKEN),
                "Guard must not echo the blocked value to stderr");
    }

    @Test
    void cleanRepositoryIsAllowed(@TempDir Path repoRoot) throws Exception {
        Path guardScript = locateGuardScript();
        Path blockedHashes = locateBlockedHashes();

        Path cleanFile = repoRoot.resolve("src/clean.txt");
        Files.createDirectories(cleanFile.getParent());
        Files.write(cleanFile, "nothing to see here\n".getBytes(StandardCharsets.UTF_8));

        ProcessResult result = runGuard(guardScript, blockedHashes, repoRoot);

        assertEquals(0, result.exitCode,
                "Guard must allow a clean repository. stdout=" + result.stdout + " stderr=" + result.stderr);
    }

    private static Path locateGuardScript() {
        Path candidate = Path.of("scripts", "entity_leak_guard.py").toAbsolutePath();
        assertTrue(Files.isRegularFile(candidate),
                "Expected guard script at " + candidate);
        return candidate;
    }

    private static Path locateBlockedHashes() {
        Path candidate = Path.of("docs", "factory-2.0", "blocked_hashes.json").toAbsolutePath();
        assertTrue(Files.isRegularFile(candidate),
                "Expected blocked hashes file at " + candidate);
        return candidate;
    }

    private static ProcessResult runGuard(Path guardScript, Path blockedHashes, Path repoRoot)
            throws IOException, InterruptedException {
        List<String> command = new ArrayList<>();
        command.add("python3");
        command.add(guardScript.toString());
        command.add("--root");
        command.add(repoRoot.toString());
        command.add("--blocked-hashes");
        command.add(blockedHashes.toString());

        ProcessBuilder pb = new ProcessBuilder(command);
        pb.directory(repoRoot.toFile());
        pb.redirectErrorStream(false);
        Process process = pb.start();

        String stdout = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        String stderr = new String(process.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);

        boolean finished = process.waitFor(60, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
            throw new IllegalStateException("Guard process did not finish within 60s");
        }
        return new ProcessResult(process.exitValue(), stdout, stderr);
    }

    private record ProcessResult(int exitCode, String stdout, String stderr) {
    }
}
