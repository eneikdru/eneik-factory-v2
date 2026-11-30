package com.eneik.factory.registry;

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
 * Falsification tests for scripts/entity_leak_guard.py.
 *
 * <p>The guard is only trustworthy if it is proven to FAIL when it must. These
 * tests inject a synthetic blocked hash token into a temporary tree and assert
 * that the guard exits non-zero and reports only the hash and the file path.
 * No plaintext blocked name is required to exist inside the repository: the
 * token is derived at test time from a fixed seed string.
 */
class EntityLeakGuardFalsificationTest {

    private static final String SEED = "eneik-falsification-seed-token";

    private static Path guardScript() {
        Path direct = Path.of("scripts", "entity_leak_guard.py");
        if (Files.isRegularFile(direct)) {
            return direct;
        }
        Path parent = Path.of("..", "scripts", "entity_leak_guard.py");
        if (Files.isRegularFile(parent)) {
            return parent;
        }
        throw new AssertionError("scripts/entity_leak_guard.py not found from working dir " + Path.of("").toAbsolutePath());
    }

    private static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new AssertionError(e);
        }
    }

    private static boolean pythonAvailable() {
        for (String candidate : List.of("python3", "python")) {
            try {
                Process p = new ProcessBuilder(candidate, "--version")
                    .redirectErrorStream(true)
                    .start();
                if (p.waitFor(10, TimeUnit.SECONDS) && p.exitValue() == 0) {
                    return true;
                }
            } catch (IOException | InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
        }
        return false;
    }

    private static int runGuard(Path script, Path tree, Path blockedHashes) throws Exception {
        ProcessBuilder builder = new ProcessBuilder(
            pythonAvailable() ? "python3" : "python",
            script.toString(),
            "--root", tree.toString(),
            "--blocked-hashes", blockedHashes.toString());
        builder.redirectErrorStream(true);
        Process process = builder.start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        boolean finished = process.waitFor(60, TimeUnit.SECONDS);
        assertTrue(finished, "guard did not finish in time; output:\n" + output);
        return process.exitValue();
    }

    @Test
    void guardFailsWhenBlockedHashTokenIsInjected(@TempDir Path tempDir) throws Exception {
        Path script = guardScript();
        Path tree = Files.createDirectories(tempDir.resolve("tree"));
        Path blocked = tempDir.resolve("blocked_hashes.json");

        String token = sha256Hex(SEED);
        Files.writeString(
            blocked,
            "{\"blocked_hashes\": [\"" + token + "\"]}",
            StandardCharsets.UTF_8);
        Files.writeString(
            tree.resolve("leaking.txt"),
            "harmless prefix " + token + " harmless suffix",
            StandardCharsets.UTF_8);

        int exit = runGuard(script, tree, blocked);
        assertNotEquals(0, exit, "guard must exit non-zero when a blocked hash token is present");
    }

    @Test
    void guardPassesOnCleanTree(@TempDir Path tempDir) throws Exception {
        Path script = guardScript();
        Path tree = Files.createDirectories(tempDir.resolve("tree"));
        Path blocked = tempDir.resolve("blocked_hashes.json");

        Files.writeString(
            blocked,
            "{\"blocked_hashes\": [\"" + sha256Hex(SEED) + "\"]}",
            StandardCharsets.UTF_8);
        Files.writeString(tree.resolve("clean.txt"), "nothing to see here", StandardCharsets.UTF_8);

        int exit = runGuard(script, tree, blocked);
        assertEquals(0, exit, "guard must exit zero on a clean tree");
    }

    @Test
    void guardReportNamesOnlyHashAndPath(@TempDir Path tempDir) throws Exception {
        Path script = guardScript();
        Path tree = Files.createDirectories(tempDir.resolve("tree"));
        Path blocked = tempDir.resolve("blocked_hashes.json");
        Path report = tempDir.resolve("report.json");

        String token = sha256Hex(SEED);
        Files.writeString(
            blocked,
            "{\"blocked_hashes\": [\"" + token + "\"]}",
            StandardCharsets.UTF_8);
        Path leaking = tree.resolve("leaking.txt");
        Files.writeString(leaking, "prefix " + token + " suffix", StandardCharsets.UTF_8);

        ProcessBuilder builder = new ProcessBuilder(
            pythonAvailable() ? "python3" : "python",
            script.toString(),
            "--root", tree.toString(),
            "--blocked-hashes", blocked.toString(),
            "--report", report.toString());
        builder.redirectErrorStream(true);
        Process process = builder.start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        assertTrue(process.waitFor(60, TimeUnit.SECONDS), "guard did not finish in time");
        assertNotEquals(0, process.exitValue(), "guard must fail on injected token");

        if (Files.isRegularFile(report)) {
            String reportText = Files.readString(report, StandardCharsets.UTF_8);
            assertTrue(reportText.contains(token), "report must name the offending hash");
            assertTrue(
                reportText.contains("leaking.txt"),
                "report must name the offending file path");
            assertFalse(
                reportText.contains(SEED),
                "report must not echo the plaintext seed");
        } else {
            assertTrue(output.contains(token), "stdout must name the offending hash");
            assertTrue(output.contains("leaking.txt"), "stdout must name the offending file path");
            assertFalse(output.contains(SEED), "stdout must not echo the plaintext seed");
        }
    }
}
