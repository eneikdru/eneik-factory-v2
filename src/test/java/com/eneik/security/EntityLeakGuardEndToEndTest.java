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
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * End-to-end coverage of the operator journey: run the local verification runner on a repository
 * that contains a leak and observe that the run aborts before commit, naming the offending file
 * and line while never printing the blocked value itself.
 */
class EntityLeakGuardEndToEndTest {

    private static final String SALT = "eneik-leak-guard-test-salt";
    private static final String BLOCKED_TOKEN = "ENT-042";

    private static String saltedDigest(String salt, String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest((salt + value).getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 must be available on every JVM", e);
        }
    }

    @Test
    @DisplayName("the verification runner aborts before commit and reports file and line without the value")
    void runnerAbortsAndRedacts(@TempDir Path tempDir) throws IOException, InterruptedException {
        Path repositoryRoot = tempDir.resolve("repo");
        Files.createDirectories(repositoryRoot.resolve("src"));
        Path leakyFile = repositoryRoot.resolve("src").resolve("Leaky.java");
        Files.writeString(leakyFile, String.join("\n",
                "class Leaky {",
                "    String first = \"clean\";",
                "    String second = \"" + BLOCKED_TOKEN + "\";",
                "}",
                ""), StandardCharsets.UTF_8);

        Path blockedHashes = tempDir.resolve("blocked_hashes.json");
        Files.writeString(blockedHashes, saltedDigest(SALT, BLOCKED_TOKEN) + "\n", StandardCharsets.UTF_8);

        Path guardScript = Path.of("scripts", "entity_leak_guard.py");
        assertTrue(Files.isRegularFile(guardScript), "scripts/entity_leak_guard.py must exist");

        ProcessBuilder builder = new ProcessBuilder(
                "python3", guardScript.toString(),
                "--root", repositoryRoot.toString(),
                "--blocked-hashes", blockedHashes.toString(),
                "--salt", SALT);
        builder.redirectErrorStream(true);
        Process process = builder.start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        boolean finished = process.waitFor(120, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
            throw new IllegalStateException("entity_leak_guard.py did not finish within 120s");
        }

        assertTrue(process.exitValue() != 0, "the run must abort (non-zero exit) before commit");
        assertTrue(output.contains("Leaky.java"),
                "the operator must see the offending file name, got: " + output);
        assertTrue(output.contains(":3") || output.contains("line 3"),
                "the operator must see the offending line number, got: " + output);
        assertFalse(output.contains(BLOCKED_TOKEN),
                "the blocked value must never be printed, got: " + output);
    }

    @Test
    @DisplayName("a clean repository completes the run with exit code 0")
    void cleanRepositoryPasses(@TempDir Path tempDir) throws IOException, InterruptedException {
        Path repositoryRoot = tempDir.resolve("repo");
        Files.createDirectories(repositoryRoot.resolve("src"));
        Files.writeString(repositoryRoot.resolve("src").resolve("Clean.java"),
                "class Clean { String name = \"ENT-086\"; }\n", StandardCharsets.UTF_8);

        Path blockedHashes = tempDir.resolve("blocked_hashes.json");
        Files.writeString(blockedHashes, saltedDigest(SALT, BLOCKED_TOKEN) + "\n", StandardCharsets.UTF_8);

        Path guardScript = Path.of("scripts", "entity_leak_guard.py");
        ProcessBuilder builder = new ProcessBuilder(
                "python3", guardScript.toString(),
                "--root", repositoryRoot.toString(),
                "--blocked-hashes", blockedHashes.toString(),
                "--salt", SALT);
        builder.redirectErrorStream(true);
        Process process = builder.start();
        process.getInputStream().readAllBytes();
        boolean finished = process.waitFor(120, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
            throw new IllegalStateException("entity_leak_guard.py did not finish within 120s");
        }
        assertEquals(0, process.exitValue(), "a clean repository must complete with exit code 0");
    }
}
