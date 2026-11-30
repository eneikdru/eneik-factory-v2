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
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Falsification tests for the blind entity leak guard.
 *
 * <p>The guard is driven as a subprocess against a temporary tree that contains an injected
 * blocked token. The token is generated at test time and only its SHA-256 digest is written to
 * the registry, so no plaintext blocked name is ever committed to the repository.
 */
class EntityLeakGuardFalsificationTest {

    private static final String GUARD_SCRIPT = "scripts/entity_leak_guard.py";

    @TempDir
    Path tempDir;

    @Test
    void injectedBlockedTokenProducesNonZeroExitAndHashOnlyReport() throws Exception {
        String blockedToken = "injected-blocked-token-" + System.nanoTime();
        String digest = sha256Hex(blockedToken);

        Path registry = tempDir.resolve("blocked_hashes.json");
        Files.writeString(registry,
                "{\"blocked_hashes\":[\"" + digest + "\"]}",
                StandardCharsets.UTF_8);

        Path leakingFile = tempDir.resolve("leaking.txt");
        Files.writeString(leakingFile, "prefix " + blockedToken + " suffix", StandardCharsets.UTF_8);

        ProcessResult result = runGuard(registry, tempDir);

        assertNotEquals(0, result.exitCode, "guard must fail when a blocked token is present");
        assertTrue(result.output.contains(digest),
                "report must name the offending hash; output was: " + result.output);
        assertTrue(!result.output.contains(blockedToken),
                "report must never echo the plaintext blocked token");
    }

    @Test
    void cleanTreeProducesZeroExit() throws Exception {
        Path registry = tempDir.resolve("blocked_hashes.json");
        Files.writeString(registry, "{\"blocked_hashes\":[]}", StandardCharsets.UTF_8);

        Path cleanFile = tempDir.resolve("clean.txt");
        Files.writeString(cleanFile, "nothing to see here", StandardCharsets.UTF_8);

        ProcessResult result = runGuard(registry, tempDir);

        assertEquals(0, result.exitCode, "guard must pass on a clean tree; output: " + result.output);
    }

    private ProcessResult runGuard(Path registry, Path scanRoot) throws IOException, InterruptedException {
        List<String> command = new ArrayList<>();
        command.add("python3");
        command.add(GUARD_SCRIPT);
        command.add("--registry");
        command.add(registry.toString());
        command.add("--root");
        command.add(scanRoot.toString());

        ProcessBuilder builder = new ProcessBuilder(command);
        builder.redirectErrorStream(true);
        Process process = builder.start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        boolean finished = process.waitFor(60, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
            throw new IllegalStateException("guard subprocess timed out");
        }
        return new ProcessResult(process.exitValue(), output);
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
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private static final class ProcessResult {
        final int exitCode;
        final String output;

        ProcessResult(int exitCode, String output) {
            this.exitCode = exitCode;
            this.output = output;
        }
    }
}
