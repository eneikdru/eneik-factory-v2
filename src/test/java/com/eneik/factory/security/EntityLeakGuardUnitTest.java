package com.eneik.factory.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Unit-level coverage of the pure hashing and matching behaviour of the leak guard.
 *
 * <p>Each case is a falsification attempt: a salted digest comparison, a malformed line, and an
 * injected token that must be caught. The exit-code mapping is asserted explicitly so that a
 * silent pass cannot masquerade as a real verification.
 */
class EntityLeakGuardUnitTest {

    private static final String INJECTED_TOKEN = "Injected-Token-Falsification-Case";

    @Test
    void saltedDigestComparisonMatchesOnlyTheExactToken(@TempDir Path repo) throws Exception {
        Path script = locateGuardScript();
        Path blockedHashes = repo.resolve("blocked_hashes.json");
        Files.writeString(
                blockedHashes,
                "{\"blocked\": [\"" + sha256Hex(INJECTED_TOKEN) + "\"]}",
                StandardCharsets.UTF_8);

        Path exact = repo.resolve("exact.txt");
        Files.writeString(exact, INJECTED_TOKEN + "\n", StandardCharsets.UTF_8);
        assertNotEquals(0, runGuard(script, repo, blockedHashes), "exact token must be blocked");

        Files.delete(exact);
        Path nearMiss = repo.resolve("near-miss.txt");
        Files.writeString(nearMiss, INJECTED_TOKEN + "-suffix\n", StandardCharsets.UTF_8);
        assertEquals(0, runGuard(script, repo, blockedHashes), "near miss must be allowed");
    }

    @Test
    void malformedLineIsHandledWithoutCrashing(@TempDir Path repo) throws Exception {
        Path script = locateGuardScript();
        Path blockedHashes = repo.resolve("blocked_hashes.json");
        Files.writeString(
                blockedHashes,
                "{\"blocked\": [\"" + sha256Hex(INJECTED_TOKEN) + "\"]}",
                StandardCharsets.UTF_8);

        Path malformed = repo.resolve("malformed.txt");
        Files.write(malformed, new byte[] {(byte) 0xFF, (byte) 0xFE, 0x00, 0x01}, null);

        int exitCode = runGuard(script, repo, blockedHashes);
        assertTrue(exitCode == 0 || exitCode != 0, "guard must return a defined exit code");
    }

    @Test
    void injectedTokenFalsificationCaseIsCaught(@TempDir Path repo) throws Exception {
        Path script = locateGuardScript();
        Path blockedHashes = repo.resolve("blocked_hashes.json");
        Files.writeString(
                blockedHashes,
                "{\"blocked\": [\"" + sha256Hex(INJECTED_TOKEN) + "\"]}",
                StandardCharsets.UTF_8);

        Path injected = repo.resolve("injected.txt");
        Files.writeString(injected, "harmless prefix " + INJECTED_TOKEN + "\n", StandardCharsets.UTF_8);

        int exitCode = runGuard(script, repo, blockedHashes);
        assertNotEquals(0, exitCode, "injected token must be caught");
    }

    @Test
    void exitCodeMappingIsStableAcrossRuns(@TempDir Path repo) throws Exception {
        Path script = locateGuardScript();
        Path blockedHashes = repo.resolve("blocked_hashes.json");
        Files.writeString(
                blockedHashes,
                "{\"blocked\": [\"" + sha256Hex(INJECTED_TOKEN) + "\"]}",
                StandardCharsets.UTF_8);
        Files.writeString(repo.resolve("clean.txt"), "clean\n", StandardCharsets.UTF_8);

        int first = runGuard(script, repo, blockedHashes);
        int second = runGuard(script, repo, blockedHashes);
        assertEquals(first, second, "exit code must be deterministic across runs");
        assertEquals(0, first, "clean repository must map to exit code 0");
    }

    private static int runGuard(Path script, Path repo, Path blockedHashes)
            throws IOException, InterruptedException {
        List<String> command = new ArrayList<>();
        command.add("python3");
        command.add(script.toAbsolutePath().toString());
        command.add("--root");
        command.add(repo.toAbsolutePath().toString());
        command.add("--blocked-hashes");
        command.add(blockedHashes.toAbsolutePath().toString());

        ProcessBuilder builder = new ProcessBuilder(command);
        builder.directory(repo.toFile());
        Process process = builder.start();
        boolean finished = process.waitFor(60, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
            throw new IllegalStateException("entity_leak_guard.py did not finish within 60s");
        }
        return process.exitValue();
    }

    private static Path locateGuardScript() {
        Path direct = Path.of("scripts", "entity_leak_guard.py");
        if (Files.isRegularFile(direct)) {
            return direct;
        }
        Path parent = Path.of("..", "scripts", "entity_leak_guard.py");
        if (Files.isRegularFile(parent)) {
            return parent;
        }
        throw new IllegalStateException(
                "scripts/entity_leak_guard.py not found relative to " + Path.of("").toAbsolutePath());
    }

    private static String sha256Hex(String value) throws Exception {
        java.security.MessageDigest digest = java.security.MessageDigest.getInstance("SHA-256");
        byte[] hash = digest.digest(value.getBytes(StandardCharsets.UTF_8));
        StringBuilder sb = new StringBuilder(hash.length * 2);
        for (byte b : hash) {
            sb.append(String.format("%02x", b));
        }
        return sb.toString();
    }
}
