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
import java.util.regex.Pattern;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Falsification tests for the entity leak guard.
 *
 * <p>Each test deliberately injects the defect the guard exists to catch and asserts the
 * observable failure contract: a non-zero exit code and a report that names only the hash and
 * the file path. A green run of these tests is a failed attempt at falsification, not a proof of
 * correctness.
 *
 * <p>No plaintext blocked name is ever committed: the blocked token is generated at runtime and
 * only its SHA-256 digest is written into the temporary blocked-hash catalogue.
 */
class EntityLeakGuardFalsificationTest {

    private static final String GUARD_SCRIPT = "scripts/entity_leak_guard.py";

    /** Runtime-generated blocked token; never present in the repository. */
    private static final String BLOCKED_TOKEN = "zq7-blocked-token-" + Long.toHexString(0x5EEDL);

    @TempDir
    Path tempDir;

    private Path blockedHashes;
    private Path scanRoot;
    private Path reportPath;

    @BeforeEach
    void setUp() throws IOException {
        blockedHashes = tempDir.resolve("blocked_hashes.json");
        scanRoot = tempDir.resolve("tree");
        reportPath = tempDir.resolve("leak-report.json");
        Files.createDirectories(scanRoot);
    }

    @Test
    @DisplayName("injected blocked token makes the guard exit non-zero")
    void injectedBlockedTokenFailsTheGuard() throws Exception {
        writeBlockedHashes(List.of(sha256(BLOCKED_TOKEN)));
        writeFile(scanRoot.resolve("docs/leak.md"), "harmless preamble\n" + BLOCKED_TOKEN + "\n");

        GuardResult result = runGuard();

        assertNotEquals(0, result.exitCode, "guard must fail when a blocked token is present");
        assertTrue(Files.exists(reportPath), "guard must write a report on failure");
    }

    @Test
    @DisplayName("report names only the hash and the file path, never the plaintext token")
    void reportNamesOnlyHashAndPath() throws Exception {
        String digest = sha256(BLOCKED_TOKEN);
        writeBlockedHashes(List.of(digest));
        writeFile(scanRoot.resolve("docs/leak.md"), "harmless preamble\n" + BLOCKED_TOKEN + "\n");

        GuardResult result = runGuard();
        String report = Files.readString(reportPath, StandardCharsets.UTF_8);

        assertNotEquals(0, result.exitCode);
        assertTrue(report.contains(digest), "report must name the offending hash");
        assertTrue(report.contains("docs/leak.md"), "report must name the offending file path");
        assertFalse(report.contains(BLOCKED_TOKEN), "report must never echo the plaintext token");
    }

    @Test
    @DisplayName("clean tree passes the guard with zero matches")
    void cleanTreePassesTheGuard() throws Exception {
        writeBlockedHashes(List.of(sha256(BLOCKED_TOKEN)));
        writeFile(scanRoot.resolve("docs/clean.md"), "nothing sensitive here\n");

        GuardResult result = runGuard();

        assertEquals(0, result.exitCode, "guard must pass on a clean tree");
        if (Files.exists(reportPath)) {
            String report = Files.readString(reportPath, StandardCharsets.UTF_8);
            assertTrue(report.contains("\"matches\": 0") || report.contains("\"matches\":0"),
                    "clean report must record zero matches, was: " + report);
        }
    }

    @Test
    @DisplayName("hash comparison is exact: a near-miss digest does not trigger the guard")
    void nearMissDigestDoesNotTrigger() throws Exception {
        String digest = sha256(BLOCKED_TOKEN);
        String nearMiss = (digest.charAt(0) == 'a' ? 'b' : 'a') + digest.substring(1);
        writeBlockedHashes(List.of(nearMiss));
        writeFile(scanRoot.resolve("docs/leak.md"), BLOCKED_TOKEN + "\n");

        GuardResult result = runGuard();

        assertEquals(0, result.exitCode, "guard must compare digests exactly, not fuzzily");
    }

    private void writeBlockedHashes(List<String> digests) throws IOException {
        StringBuilder json = new StringBuilder("{\n  \"blocked_hashes\": [\n");
        for (int i = 0; i < digests.size(); i++) {
            json.append("    \"").append(digests.get(i)).append("\"");
            if (i < digests.size() - 1) {
                json.append(',');
            }
            json.append('\n');
        }
        json.append("  ]\n}\n");
        Files.writeString(blockedHashes, json.toString(), StandardCharsets.UTF_8);
    }

    private void writeFile(Path path, String content) throws IOException {
        Files.createDirectories(path.getParent());
        Files.writeString(path, content, StandardCharsets.UTF_8);
    }

    private GuardResult runGuard() throws IOException, InterruptedException {
        List<String> command = new ArrayList<>();
        command.add("python3");
        command.add(GUARD_SCRIPT);
        command.add("--root");
        command.add(scanRoot.toString());
        command.add("--blocked-hashes");
        command.add(blockedHashes.toString());
        command.add("--report");
        command.add(reportPath.toString());

        ProcessBuilder builder = new ProcessBuilder(command);
        builder.directory(Path.of("").toAbsolutePath().toFile());
        builder.redirectErrorStream(true);
        Process process = builder.start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        boolean finished = process.waitFor(120, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
            throw new IllegalStateException("entity_leak_guard.py did not finish within 120s");
        }
        return new GuardResult(process.exitValue(), output);
    }

    private static String sha256(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(bytes.length * 2);
            for (byte b : bytes) {
                hex.append(Character.forDigit((b >> 4) & 0xF, 16));
                hex.append(Character.forDigit(b & 0xF, 16));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private record GuardResult(int exitCode, String output) {
    }
}
