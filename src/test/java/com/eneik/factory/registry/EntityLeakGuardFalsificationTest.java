package com.eneik.factory.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Falsification suite for {@code scripts/entity_leak_guard.py}.
 *
 * <p>The guard is driven as a subprocess against a seeded leaking tree. The
 * blocked token is generated at test time and only its hash is written to the
 * fixture, so no plaintext blocked name exists inside the repository.</p>
 */
class EntityLeakGuardFalsificationTest {

    private static final Path GUARD = Path.of("scripts", "entity_leak_guard.py");

    @Test
    @DisplayName("guard returns non-zero and names only hash and path for an injected blocked token")
    void guardCatchesInjectedBlockedToken(@TempDir Path tempDir) throws Exception {
        String syntheticToken = "synthetic-blocked-token-" + System.nanoTime();
        String tokenHash = sha256Hex(syntheticToken);

        Path blockedHashes = tempDir.resolve("blocked_hashes.json");
        Files.writeString(blockedHashes, "{\"hashes\": [\"" + tokenHash + "\"]}", StandardCharsets.UTF_8);

        Path leakingTree = Files.createDirectories(tempDir.resolve("tree"));
        Path leakingFile = leakingTree.resolve("leak.txt");
        Files.writeString(leakingFile, "prefix " + syntheticToken + " suffix", StandardCharsets.UTF_8);

        ProcessResult result = runGuard(blockedHashes, leakingTree);

        assertNotEquals(0, result.exitCode, "guard must exit non-zero when a blocked token is present");
        String report = result.stdout + result.stderr;
        assertTrue(report.contains(tokenHash), "report must name the offending hash");
        assertTrue(report.contains("leak.txt"), "report must name the offending file path");
        assertTrue(!report.contains(syntheticToken), "report must never echo the plaintext blocked token");
    }

    @Test
    @DisplayName("guard returns zero on a clean tree with no blocked tokens")
    void guardPassesCleanTree(@TempDir Path tempDir) throws Exception {
        Path blockedHashes = tempDir.resolve("blocked_hashes.json");
        Files.writeString(blockedHashes, "{\"hashes\": []}", StandardCharsets.UTF_8);

        Path cleanTree = Files.createDirectories(tempDir.resolve("tree"));
        Files.writeString(cleanTree.resolve("clean.txt"), "nothing to see here", StandardCharsets.UTF_8);

        ProcessResult result = runGuard(blockedHashes, cleanTree);

        assertEquals(0, result.exitCode, "guard must exit zero on a clean tree");
    }

    private static ProcessResult runGuard(Path blockedHashes, Path tree) throws IOException, InterruptedException {
        ProcessBuilder builder = new ProcessBuilder(
                "python3", GUARD.toString(),
                "--blocked-hashes", blockedHashes.toString(),
                "--root", tree.toString());
        builder.redirectErrorStream(false);
        Process process = builder.start();
        String stdout = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        String stderr = new String(process.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);
        boolean finished = process.waitFor(60, TimeUnit.SECONDS);
        assertTrue(finished, "guard process must terminate within 60 seconds");
        return new ProcessResult(process.exitValue(), stdout, stderr);
    }

    private static String sha256Hex(String value) throws NoSuchAlgorithmException {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        byte[] bytes = digest.digest(value.getBytes(StandardCharsets.UTF_8));
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            sb.append(String.format("%02x", b));
        }
        return sb.toString();
    }

    private static final class ProcessResult {
        private final int exitCode;
        private final String stdout;
        private final String stderr;

        private ProcessResult(int exitCode, String stdout, String stderr) {
            this.exitCode = exitCode;
            this.stdout = stdout;
            this.stderr = stderr;
        }
    }
}
