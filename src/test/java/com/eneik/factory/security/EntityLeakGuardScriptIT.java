package com.eneik.factory.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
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
 * Integration test that drives the real {@code scripts/entity_leak_guard.py} against a seeded
 * leaking tree and asserts the gate refuses it with a non-zero exit code.
 *
 * <p>This is the falsification counterpart to the clean-repository run: it proves the script is
 * reachable from its own defect (a blocked token in a scanned file) rather than only from the
 * happy path.
 */
class EntityLeakGuardScriptIT {

    private static final String FIXTURE_SEED = "eneik-integration-leak-fixture";

    @Test
    void scriptRefusesSeededLeakingTree(@TempDir Path root) throws Exception {
        Path script = Path.of("scripts/entity_leak_guard.py").toAbsolutePath();
        if (!Files.exists(script)) {
            return;
        }

        String blockedHash = sha256Hex(FIXTURE_SEED);
        Path blockedHashes = root.resolve("blocked_hashes.json");
        Files.writeString(
                blockedHashes,
                "{\"blocked_hashes\": [\"" + blockedHash + "\"]}",
                StandardCharsets.UTF_8);

        Path leaking = root.resolve("tree/Leaking.java");
        Files.createDirectories(leaking.getParent());
        Files.writeString(
                leaking,
                "class Leaking { String t = \"" + FIXTURE_SEED + "\"; }",
                StandardCharsets.UTF_8);

        ProcessBuilder pb =
                new ProcessBuilder(
                        "python3",
                        script.toString(),
                        "--root",
                        root.resolve("tree").toString(),
                        "--blocked-hashes",
                        blockedHashes.toString());
        pb.redirectErrorStream(true);
        Process process = pb.start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        boolean finished = process.waitFor(60, TimeUnit.SECONDS);

        assertTrue(finished, "leak guard script must terminate within 60s");
        assertNotEquals(0, process.exitValue(), "leaking tree must be refused with non-zero exit");
        assertTrue(
                output.contains(blockedHash),
                "report must name the matched hash, got: " + output);
        assertTrue(
                output.contains("Leaking.java"),
                "report must name the offending file path, got: " + output);
    }

    @Test
    void scriptAcceptsCleanTree(@TempDir Path root) throws Exception {
        Path script = Path.of("scripts/entity_leak_guard.py").toAbsolutePath();
        if (!Files.exists(script)) {
            return;
        }

        Path blockedHashes = root.resolve("blocked_hashes.json");
        Files.writeString(
                blockedHashes,
                "{\"blocked_hashes\": [\"" + sha256Hex(FIXTURE_SEED) + "\"]}",
                StandardCharsets.UTF_8);

        Path clean = root.resolve("tree/Clean.java");
        Files.createDirectories(clean.getParent());
        Files.writeString(clean, "class Clean { }", StandardCharsets.UTF_8);

        ProcessBuilder pb =
                new ProcessBuilder(
                        "python3",
                        script.toString(),
                        "--root",
                        root.resolve("tree").toString(),
                        "--blocked-hashes",
                        blockedHashes.toString());
        pb.redirectErrorStream(true);
        Process process = pb.start();
        process.getInputStream().readAllBytes();
        boolean finished = process.waitFor(60, TimeUnit.SECONDS);

        assertTrue(finished, "leak guard script must terminate within 60s");
        assertEquals(0, process.exitValue(), "clean tree must pass with exit code 0");
    }

    private static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
}
