package com.eneik.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Falsification tests for the blind SHA-256 leak guard.
 *
 * <p>The guard is a Python script; these tests invoke it as a subprocess so the
 * assertion is on the real exit code and the real stdout, not on a re-implementation.
 */
class EntityLeakGuardTest {

    private static final String GUARD = "scripts/entity_leak_guard.py";

    @TempDir
    Path tempDir;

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
            throw new IllegalStateException(e);
        }
    }

    private ProcessResult runGuard(Path registry, Path surface) throws IOException, InterruptedException {
        ProcessBuilder builder = new ProcessBuilder(
                "python3", GUARD,
                "--registry", registry.toString(),
                "--surface", surface.toString());
        builder.redirectErrorStream(true);
        Process process = builder.start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        assertTrue(process.waitFor(60, TimeUnit.SECONDS), "guard did not terminate");
        return new ProcessResult(process.exitValue(), output);
    }

    private Path writeRegistry(String... hashes) throws IOException {
        StringBuilder sb = new StringBuilder("{\"version\":1,\"algorithm\":\"sha256\",\"hashes\":[");
        for (int i = 0; i < hashes.length; i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append('"').append(hashes[i]).append('"');
        }
        sb.append("]}");
        Path registry = tempDir.resolve("blocked_hashes.json");
        Files.writeString(registry, sb.toString(), StandardCharsets.UTF_8);
        return registry;
    }

    @Test
    void injectedBlockedTokenIsCaughtAndOnlyHashIsReported() throws Exception {
        String blockedName = "forbidden-entity-alpha";
        String blockedHash = sha256Hex(blockedName);
        Path registry = writeRegistry(blockedHash);

        Path surface = tempDir.resolve("surface");
        Files.createDirectories(surface);
        Path artefact = surface.resolve("prompt.txt");
        Files.writeString(artefact,
                "line one is clean\nthis line mentions " + blockedName + " inline\n",
                StandardCharsets.UTF_8);

        ProcessResult result = runGuard(registry, surface);

        assertEquals(1, result.exitCode(), "guard must exit non-zero on a blocked token");
        assertTrue(result.output().contains(artefact.toString()),
                "report must contain the file path");
        assertTrue(result.output().contains(":2"), "report must contain the line number");
        assertTrue(result.output().contains(blockedHash.substring(0, 12)),
                "report must contain the hash prefix");
        assertFalse(result.output().contains(blockedName),
                "report must never contain the plaintext blocked name");
    }

    @Test
    void cleanTreeExitsZeroAndReportsCounts() throws Exception {
        Path registry = writeRegistry(sha256Hex("forbidden-entity-alpha"));

        Path surface = tempDir.resolve("clean");
        Files.createDirectories(surface);
        Files.writeString(surface.resolve("a.txt"), "nothing to see here\n", StandardCharsets.UTF_8);
        Files.writeString(surface.resolve("b.txt"), "also clean\n", StandardCharsets.UTF_8);

        ProcessResult result = runGuard(registry, surface);

        assertEquals(0, result.exitCode(), "clean tree must exit zero");
        assertTrue(result.output().contains("2 file(s) scanned"),
                "report must state how many files were scanned");
        assertTrue(result.output().contains("1 hash(es) compared"),
                "report must state how many hashes were compared");
    }

    @Test
    void guardSourceContainsNoPlaintextBlockedName() throws Exception {
        Path guardSource = Path.of(GUARD);
        assertTrue(Files.exists(guardSource), "guard script must exist");
        List<String> lines = Files.readAllLines(guardSource, StandardCharsets.UTF_8);
        String joined = String.join("\n", lines);
        assertFalse(joined.contains("forbidden-entity-alpha"),
                "guard source must not embed a plaintext blocked name");
    }

    private record ProcessResult(int exitCode, String output) {
    }
}
