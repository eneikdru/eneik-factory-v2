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
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Verifies the blind SHA-256 entity leak guard contract.
 *
 * <p>The guard is a Python script; these tests exercise it as a black box so
 * the acceptance criteria are checked against the real executable, not a
 * re-implementation. The salt is fixed so digests are reproducible.
 */
class EntityLeakGuardTest {

    private static final String SALT = "test-salt-fixed-seed";
    private static final String GUARD = "scripts/entity_leak_guard.py";
    private static final String BLOCKLIST = "docs/factory-2.0/blocked_hashes.json";

    @TempDir
    Path tempDir;

    @Test
    void reportsFileAndLineAndExitsNonZeroWhenBlockedTokenPresent() throws Exception {
        String blockedName = "BlockedEntityAlpha";
        Path blocklist = writeBlocklist(blockedName, "ENT-001");
        Path target = tempDir.resolve("leaky.txt");
        Files.writeString(
                target,
                "clean line\nthis line mentions " + blockedName + " inline\n",
                StandardCharsets.UTF_8);

        ProcessResult result = runGuard(target, blocklist);

        assertEquals(1, result.exitCode, "blocked token must exit non-zero");
        assertTrue(result.stderr.contains("leaky.txt:2"), "must report file and line: " + result.stderr);
        assertTrue(result.stderr.contains("ENT-001"), "must report opaque label: " + result.stderr);
        assertFalse(result.stderr.contains(blockedName), "guard must not echo the plaintext name");
    }

    @Test
    void exitsZeroAndPrintsSummaryOnCleanState() throws Exception {
        Path blocklist = writeBlocklist("BlockedEntityBeta", "ENT-002");
        Path target = tempDir.resolve("clean.txt");
        Files.writeString(target, "nothing to see here\n", StandardCharsets.UTF_8);

        ProcessResult result = runGuard(target, blocklist);

        assertEquals(0, result.exitCode, "clean state must exit zero: " + result.stderr);
        assertTrue(result.stdout.contains("scanned"), "must print scanned-artifact summary: " + result.stdout);
    }

    @Test
    void guardSourceAndBlocklistContainNoPlaintextBlockedNames() throws Exception {
        String blockedName = "BlockedEntityGamma";
        Path blocklist = writeBlocklist(blockedName, "ENT-003");

        String blocklistText = Files.readString(blocklist, StandardCharsets.UTF_8);
        String guardText = Files.readString(Path.of(GUARD), StandardCharsets.UTF_8);

        assertFalse(blocklistText.contains(blockedName), "blocklist must not contain plaintext names");
        assertFalse(guardText.contains(blockedName), "guard source must not contain plaintext names");
        assertTrue(blocklistText.contains(sha256Hex(SALT + blockedName)), "blocklist must store the salted digest");
    }

    @Test
    void failsLoudlyWhenScanTargetMissing() throws Exception {
        Path blocklist = writeBlocklist("BlockedEntityDelta", "ENT-004");
        Path missing = tempDir.resolve("does-not-exist");

        ProcessResult result = runGuard(missing, blocklist);

        assertNotEquals(0, result.exitCode, "missing target must not exit zero");
        assertTrue(result.stderr.contains("does not exist"), "must fail loudly: " + result.stderr);
    }

    private Path writeBlocklist(String plaintextName, String label) throws IOException {
        Path blocklist = tempDir.resolve("blocked_hashes.json");
        String json = "{\n  \"blocked\": {\n    \"" + sha256Hex(SALT + plaintextName) + "\": \"" + label + "\"\n  }\n}\n";
        Files.writeString(blocklist, json, StandardCharsets.UTF_8);
        return blocklist;
    }

    private ProcessResult runGuard(Path target, Path blocklist) throws Exception {
        ProcessBuilder builder = new ProcessBuilder(
                "python3", GUARD, target.toString(), "--blocklist", blocklist.toString(), "--salt", SALT);
        builder.redirectErrorStream(false);
        Process process = builder.start();
        String stdout = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        String stderr = new String(process.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);
        assertTrue(process.waitFor(60, TimeUnit.SECONDS), "guard process timed out");
        return new ProcessResult(process.exitValue(), stdout, stderr);
    }

    private static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exc) {
            throw new IllegalStateException(exc);
        }
    }

    private record ProcessResult(int exitCode, String stdout, String stderr) {}
}
