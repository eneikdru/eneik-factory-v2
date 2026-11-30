package com.eneik.factory.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * End-to-end verification of the operator journey.
 *
 * <p>Simulates a real repository containing a leak, runs the local verification runner
 * (the guard script as the operator invokes it), and asserts that:
 * <ul>
 *   <li>the run aborts before commit (non-zero exit code),</li>
 *   <li>the operator sees the offending file and line,</li>
 *   <li>the blocked value itself is never printed.</li>
 * </ul>
 *
 * <p>Determinism: fixed salt, fixed fixtures, no wall-clock or random input.
 */
class EntityLeakGuardEndToEndTest {

    private static final String FIXED_SALT = "e2e-test-fixed-salt-0003";

    @TempDir
    Path tempDir;

    @Test
    void operatorJourneyAbortsBeforeCommitAndReportsFileAndLineWithoutLeakingValue() throws Exception {
        Path repo = Files.createDirectories(tempDir.resolve("operator-repo"));
        String token = "ENT-086";

        Path blocked = repo.resolve("blocked_hashes.json");
        Files.writeString(
                blocked,
                "{\"salt\":\"" + FIXED_SALT + "\",\"hashes\":[\"" + sha256Hex(FIXED_SALT + token) + "\"]}",
                StandardCharsets.UTF_8);

        Path offending = repo.resolve("src/main/java/com/eneik/factory/registry/EntityRecord.java");
        Files.createDirectories(offending.getParent());
        Files.writeString(
                offending,
                "package com.eneik.factory.registry;\n\n// leaked " + token + "\n",
                StandardCharsets.UTF_8);

        GuardResult result = runGuard(repo, blocked);

        assertEquals(1, result.exitCode, "the run must abort before commit when a leak is present");
        assertTrue(
                result.stderr.contains("src/main/java/com/eneik/factory/registry/EntityRecord.java"),
                "the operator must see the offending file");
        assertTrue(result.stderr.contains(":3"), "the operator must see the offending line number");
        assertFalse(result.stderr.contains(token), "the blocked value must never be printed");
        assertFalse(result.stdout.contains(token), "the blocked value must never be printed");
    }

    @Test
    void operatorJourneyOnCleanRepositoryCompletes() throws Exception {
        Path repo = Files.createDirectories(tempDir.resolve("operator-repo-clean"));
        Path blocked = repo.resolve("blocked_hashes.json");
        Files.writeString(
                blocked,
                "{\"salt\":\"" + FIXED_SALT + "\",\"hashes\":[\"" + sha256Hex(FIXED_SALT + "ENT-086") + "\"]}",
                StandardCharsets.UTF_8);

        Path clean = repo.resolve("src/main/java/com/eneik/factory/registry/EntityRecord.java");
        Files.createDirectories(clean.getParent());
        Files.writeString(clean, "package com.eneik.factory.registry;\n\n// ENT-001\n", StandardCharsets.UTF_8);

        GuardResult result = runGuard(repo, blocked);

        assertEquals(0, result.exitCode, "a clean repository must complete the operator journey");
    }

    private GuardResult runGuard(Path repoRoot, Path blockedHashes) throws Exception {
        Path script = Path.of("scripts", "entity_leak_guard.py").toAbsolutePath();
        List<String> command = new ArrayList<>();
        command.add("python3");
        command.add(script.toString());
        command.add("--root");
        command.add(repoRoot.toString());
        command.add("--blocked-hashes");
        command.add(blockedHashes.toString());

        ProcessBuilder builder = new ProcessBuilder(command);
        builder.directory(repoRoot.toFile());
        Process process = builder.start();
        String stdout = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        String stderr = new String(process.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);
        int exitCode = process.waitFor();
        return new GuardResult(exitCode, stdout, stderr);
    }

    private static String sha256Hex(String value) throws NoSuchAlgorithmException {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
    }

    private record GuardResult(int exitCode, String stdout, String stderr) {}
}
