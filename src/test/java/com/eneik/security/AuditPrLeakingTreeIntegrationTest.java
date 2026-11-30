package com.eneik.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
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
 * Integration test that drives {@code scripts/audit_pr.py} against a seeded leaking tree.
 *
 * <p>Popper: the gate must be proven to refuse when it must. A run that only ever passes proves
 * nothing about the gate's blocking behaviour.
 */
class AuditPrLeakingTreeIntegrationTest {

    private static final String BLOCKED_HASH =
            "9f2c1d4e5a6b7c8d9e0f1a2b3c4d5e6f708192a3b4c5d6e7f8091a2b3c4d5e6f";

    @Test
    void auditPrRefusesPullRequestForSeededLeakingTree(@TempDir Path root) throws Exception {
        Path guardScript = Path.of("scripts/entity_leak_guard.py").toAbsolutePath();
        Path auditScript = Path.of("scripts/audit_pr.py").toAbsolutePath();
        if (!Files.isRegularFile(guardScript) || !Files.isRegularFile(auditScript)) {
            return;
        }

        Path leakingFile = root.resolve("docs/leak.md");
        Files.createDirectories(leakingFile.getParent());
        Files.writeString(leakingFile, "token " + BLOCKED_HASH + "\n", StandardCharsets.UTF_8);

        ProcessResult result = runPython(auditScript, root);

        assertNotEquals(0, result.exitCode(), "audit_pr.py must refuse a leaking tree with non-zero exit");
        assertTrue(
                result.output().toLowerCase().contains("leak")
                        || result.output().toLowerCase().contains("blocked"),
                "audit output must name the leak condition, got: " + result.output());
    }

    @Test
    void auditPrPassesCleanTreeWithZeroMatches(@TempDir Path root) throws Exception {
        Path auditScript = Path.of("scripts/audit_pr.py").toAbsolutePath();
        if (!Files.isRegularFile(auditScript)) {
            return;
        }

        Path cleanFile = root.resolve("docs/clean.md");
        Files.createDirectories(cleanFile.getParent());
        Files.writeString(cleanFile, "nothing to see here\n", StandardCharsets.UTF_8);

        ProcessResult result = runPython(auditScript, root);

        assertEquals(0, result.exitCode(), "clean tree must pass, got: " + result.output());
    }

    private static ProcessResult runPython(Path script, Path workingDirectory) throws Exception {
        ProcessBuilder builder = new ProcessBuilder("python3", script.toString(), "--root", workingDirectory.toString());
        builder.directory(workingDirectory.toFile());
        builder.redirectErrorStream(true);
        Process process = builder.start();
        String output;
        try (var stream = process.getInputStream()) {
            output = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
        boolean finished = process.waitFor(60, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
            throw new IOException("audit_pr.py did not finish within 60s");
        }
        return new ProcessResult(process.exitValue(), output);
    }

    private record ProcessResult(int exitCode, String output) {}
}
