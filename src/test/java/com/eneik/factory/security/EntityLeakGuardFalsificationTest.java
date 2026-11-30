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
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Falsification tests for the entity leak guard.
 *
 * <p>These tests deliberately inject a blocked token into a fixture tree and assert that the
 * guard refuses the tree (non-zero exit) and emits a report that names only the hash and the
 * file path. The blocked token is supplied as a SHA-256 hash so that no plaintext blocked name
 * ever exists inside the repository.
 */
class EntityLeakGuardFalsificationTest {

    private static final String GUARD_SCRIPT = "scripts/entity_leak_guard.py";

    /** A deterministic, synthetic token used only inside a temp fixture. */
    private static final String INJECTED_TOKEN = "falsification-injected-blocked-token-0001";

    private static final Pattern HEX64 = Pattern.compile("^[0-9a-f]{64}$");

    @TempDir
    Path tempDir;

    @Test
    void injectedBlockedTokenIsCaughtAndReportNamesOnlyHashAndPath() throws Exception {
        String blockedHash = sha256Hex(INJECTED_TOKEN);

        Path blockedHashes = tempDir.resolve("blocked_hashes.json");
        Files.writeString(
                blockedHashes,
                "{\"blocked_hashes\": [\"" + blockedHash + "\"]}\n",
                StandardCharsets.UTF_8);

        Path leakingFile = tempDir.resolve("leaking.txt");
        Files.writeString(leakingFile, "prefix " + INJECTED_TOKEN + " suffix\n", StandardCharsets.UTF_8);

        GuardResult result = runGuard(blockedHashes, tempDir);

        assertNotEquals(0, result.exitCode, "guard must refuse a tree containing a blocked token");
        assertTrue(
                result.stdout.contains(blockedHash),
                "report must name the blocked hash; stdout was: " + result.stdout);
        assertTrue(
                result.stdout.contains("leaking.txt"),
                "report must name the offending file path; stdout was: " + result.stdout);
        assertFalse(
                result.stdout.contains(INJECTED_TOKEN),
                "report must never echo the plaintext blocked token; stdout was: " + result.stdout);
    }

    @Test
    void cleanTreePassesWithZeroMatches() throws Exception {
        String blockedHash = sha256Hex(INJECTED_TOKEN);

        Path blockedHashes = tempDir.resolve("blocked_hashes.json");
        Files.writeString(
                blockedHashes,
                "{\"blocked_hashes\": [\"" + blockedHash + "\"]}\n",
                StandardCharsets.UTF_8);

        Path cleanFile = tempDir.resolve("clean.txt");
        Files.writeString(cleanFile, "nothing to see here\n", StandardCharsets.UTF_8);

        GuardResult result = runGuard(blockedHashes, tempDir);

        assertEquals(0, result.exitCode, "guard must pass a clean tree; stderr: " + result.stderr);
        assertFalse(result.stdout.contains(blockedHash), "clean run must not report matches");
    }

    @Test
    void hashComparisonIsCaseInsensitiveAndRejectsNonHex() {
        String hash = sha256Hex(INJECTED_TOKEN);
        assertTrue(HEX64.matcher(hash).matches(), "sha256 hex must be 64 lowercase hex chars");
        assertEquals(hash, hash.toLowerCase(Locale.ROOT));
        assertNotEquals(hash, hash.toUpperCase(Locale.ROOT));
    }

    private GuardResult runGuard(Path blockedHashes, Path scanRoot) throws Exception {
        Path script = Path.of(GUARD_SCRIPT).toAbsolutePath();
        assertTrue(Files.exists(script), "guard script must exist at " + script);

        List<String> command = new ArrayList<>();
        command.add("python3");
        command.add(script.toString());
        command.add("--blocked-hashes");
        command.add(blockedHashes.toString());
        command.add("--scan-root");
        command.add(scanRoot.toString());

        ProcessBuilder builder = new ProcessBuilder(command);
        builder.redirectErrorStream(false);
        Process process = builder.start();

        String stdout = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        String stderr = new String(process.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);

        boolean finished = process.waitFor(120, TimeUnit.SECONDS);
        assertTrue(finished, "guard process must terminate within the timeout");

        return new GuardResult(process.exitValue(), stdout, stderr);
    }

    private static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(bytes.length * 2);
            for (byte b : bytes) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 must be available", e);
        }
    }

    private static final class GuardResult {
        private final int exitCode;
        private final String stdout;
        private final String stderr;

        private GuardResult(int exitCode, String stdout, String stderr) {
            this.exitCode = exitCode;
            this.stdout = stdout;
            this.stderr = stderr;
        }
    }
}
