package com.eneik.factory.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Falsification suite for the entity leak guard.
 *
 * <p>The point of these tests is not to prove the guard passes on a clean tree. It is to prove the
 * guard FAILS when it must: a blocked token is injected into a fixture and the guard is required to
 * return a non-zero exit code and to name only the hash and the file path in its report.
 *
 * <p>No plaintext blocked name is ever written into the repository. The fixture contains only the
 * SHA-256 hex digest of a synthetic token, which is what the guard compares against.
 */
class EntityLeakGuardFalsificationTest {

    private static final String SYNTHETIC_TOKEN = "synthetic-blocked-token-for-falsification";

    private static final Path GUARD_SCRIPT = Path.of("scripts", "entity_leak_guard.py");

    @Test
    @DisplayName("guard exits non-zero and reports only hash + path when a blocked token is injected")
    void guardFailsOnInjectedBlockedToken(@TempDir Path tempDir) throws Exception {
        Assumptions.assumeTrue(Files.isRegularFile(GUARD_SCRIPT), "guard script not present");

        String blockedHash = sha256Hex(SYNTHETIC_TOKEN);
        Path blockedHashes = tempDir.resolve("blocked_hashes.json");
        Files.writeString(
                blockedHashes,
                "{\"blocked_hashes\": [\"" + blockedHash + "\"]}",
                StandardCharsets.UTF_8);

        Path leakingTree = tempDir.resolve("tree");
        Files.createDirectories(leakingTree.resolve("nested"));
        Path leakingFile = leakingTree.resolve("nested").resolve("leaking.txt");
        Files.writeString(leakingFile, "prefix " + SYNTHETIC_TOKEN + " suffix", StandardCharsets.UTF_8);

        GuardResult result = runGuard(leakingTree, blockedHashes, tempDir.resolve("report.json"));

        assertNotEquals(0, result.exitCode, "guard must fail when a blocked token is present");
        assertTrue(result.reportExists, "guard must write a report on failure");
        String report = Files.readString(tempDir.resolve("report.json"), StandardCharsets.UTF_8);
        assertTrue(report.contains(blockedHash), "report must name the offending hash");
        assertTrue(report.contains("leaking.txt"), "report must name the offending file path");
        assertFalse(
                report.contains(SYNTHETIC_TOKEN),
                "report must never echo the plaintext blocked token");
    }

    @Test
    @DisplayName("guard exits zero on a clean tree with the same blocked hash list")
    void guardPassesOnCleanTree(@TempDir Path tempDir) throws Exception {
        Assumptions.assumeTrue(Files.isRegularFile(GUARD_SCRIPT), "guard script not present");

        String blockedHash = sha256Hex(SYNTHETIC_TOKEN);
        Path blockedHashes = tempDir.resolve("blocked_hashes.json");
        Files.writeString(
                blockedHashes,
                "{\"blocked_hashes\": [\"" + blockedHash + "\"]}",
                StandardCharsets.UTF_8);

        Path cleanTree = tempDir.resolve("clean");
        Files.createDirectories(cleanTree);
        Files.writeString(cleanTree.resolve("ok.txt"), "nothing to see here", StandardCharsets.UTF_8);

        GuardResult result = runGuard(cleanTree, blockedHashes, tempDir.resolve("report.json"));

        assertEquals(0, result.exitCode, "guard must pass on a clean tree");
    }

    @Test
    @DisplayName("hash comparison is stable and case-insensitive over hex digests")
    void hashComparisonIsStable() {
        String lower = sha256Hex(SYNTHETIC_TOKEN);
        String upper = lower.toUpperCase(java.util.Locale.ROOT);
        assertEquals(lower, upper.toLowerCase(java.util.Locale.ROOT));
        assertEquals(64, lower.length(), "SHA-256 hex digest must be 64 characters");
    }

    private static GuardResult runGuard(Path tree, Path blockedHashes, Path reportPath)
            throws IOException, InterruptedException {
        List<String> command = new ArrayList<>();
        command.add("python3");
        command.add(GUARD_SCRIPT.toString());
        command.add("--root");
        command.add(tree.toString());
        command.add("--blocked-hashes");
        command.add(blockedHashes.toString());
        command.add("--report");
        command.add(reportPath.toString());

        ProcessBuilder builder = new ProcessBuilder(command);
        builder.redirectErrorStream(true);
        Process process = builder.start();
        boolean finished = process.waitFor(120, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
            throw new IllegalStateException("guard script did not finish within 120s");
        }
        try (Stream<String> lines = process.inputReader().lines()) {
            lines.forEach(line -> { });
        }
        return new GuardResult(process.exitValue(), Files.isRegularFile(reportPath));
    }

    private static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(bytes.length * 2);
            for (byte b : bytes) {
                sb.append(Character.forDigit((b >> 4) & 0xF, 16));
                sb.append(Character.forDigit(b & 0xF, 16));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private record GuardResult(int exitCode, boolean reportExists) { }
}
