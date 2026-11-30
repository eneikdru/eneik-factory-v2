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
import java.util.HexFormat;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Integration-level gate test: drives the guard CLI against a seeded leaking
 * tree and asserts the PR step is refused (non-zero exit).
 *
 * <p>This is the falsification counterpart to the clean-run test: it proves the
 * gate blocks, not merely that it passes when nothing is wrong.
 */
class EntityLeakGuardCliGateTest {

    private static final String GUARD_RELATIVE = "scripts/entity_leak_guard.py";

    private static Path repositoryRoot() {
        Path current = Path.of("").toAbsolutePath();
        while (current != null) {
            if (Files.isRegularFile(current.resolve(GUARD_RELATIVE))) {
                return current;
            }
            current = current.getParent();
        }
        throw new IllegalStateException("could not locate repository root containing " + GUARD_RELATIVE);
    }

    private static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is required by the JVM specification", e);
        }
    }

    @Test
    void seededLeakingTreeRefusesTheGate(@TempDir Path tempDir) throws Exception {
        String token = "seeded-leak-" + System.nanoTime();
        String digest = sha256Hex(token);

        Path tree = Files.createDirectories(tempDir.resolve("tree"));
        Path leaking = tree.resolve("src/main/java/Seeded.java");
        Files.createDirectories(leaking.getParent());
        Files.writeString(leaking, "class Seeded { String s = \"" + token + "\"; }\n", StandardCharsets.UTF_8);

        Path registry = tempDir.resolve("blocked_hashes.json");
        Files.writeString(registry, "{\"blocked_hashes\": [\"" + digest + "\"]}", StandardCharsets.UTF_8);

        Path guard = repositoryRoot().resolve(GUARD_RELATIVE);
        ProcessBuilder builder = new ProcessBuilder(
                "python3", guard.toString(),
                "--root", tree.toString(),
                "--registry", registry.toString(),
                "--json");
        builder.directory(repositoryRoot().toFile());
        Process process = builder.start();
        String stdout = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        String stderr = new String(process.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);
        boolean finished = process.waitFor(120, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
            throw new IllegalStateException("entity_leak_guard.py did not finish within 120s");
        }

        assertEquals(1, process.exitValue(),
                () -> "the gate must refuse a leaking tree; stdout=" + stdout + " stderr=" + stderr);
        assertTrue(stdout.contains("\"leaked\": true"),
                () -> "JSON report must mark the scan as leaked; got: " + stdout);
        assertTrue(stdout.contains(digest.substring(0, 12)),
                () -> "JSON report must include the hash prefix; got: " + stdout);
        assertFalse(stdout.contains(token),
                "JSON report must never print the plaintext blocked token");
    }
}
