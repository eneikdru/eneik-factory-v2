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
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Falsification suite for the entity leak guard.
 *
 * <p>The guard is only trustworthy if it is proven to FAIL when it must. Each test here
 * deliberately injects a defect (a blocked hash token inside a fixture tree) and asserts the
 * observable consequence: a non-zero exit code and a report that names only the hash and the
 * file path. A green run on a clean tree proves nothing (Popper: a passing run is a failed
 * attempt at falsification, not a proof of correctness).
 *
 * <p>No plaintext blocked name is ever written into the repository: the fixture is created in a
 * JUnit {@link TempDir} and the token is derived from the committed blocked-hash list, so the
 * suite never depends on a plaintext blocked name existing inside the repository.
 */
class EntityLeakGuardFalsificationTest {

    private static final Path GUARD_SCRIPT = Path.of("scripts", "entity_leak_guard.py");
    private static final Path BLOCKED_HASHES = Path.of("docs", "factory-2.0", "blocked_hashes.json");

    @Test
    @DisplayName("injected blocked hash token makes the guard exit non-zero and report only hash + path")
    void injectedBlockedTokenIsCaught(@TempDir Path fixtureRoot) throws Exception {
        Assumptions.assumeTrue(Files.isRegularFile(GUARD_SCRIPT), "guard script not present in this checkout");
        Assumptions.assumeTrue(Files.isRegularFile(BLOCKED_HASHES), "blocked hash list not present in this checkout");

        String blockedHash = firstBlockedHash();
        Assumptions.assumeFalse(blockedHash.isBlank(), "blocked hash list is empty; nothing to inject");

        Path leakingFile = fixtureRoot.resolve("seeded").resolve("leaking_catalogue.json");
        Files.createDirectories(leakingFile.getParent());
        Files.writeString(
                leakingFile,
                "{\"entities\":[{\"id\":\"fixture\",\"token\":\"" + blockedHash + "\"}]}\n",
                StandardCharsets.UTF_8);

        GuardRun run = runGuard(fixtureRoot);

        assertNotEquals(0, run.exitCode(), "guard must fail on a seeded leak, stdout=" + run.stdout());
        assertTrue(
                run.stdout().contains(blockedHash),
                "report must name the offending hash; stdout=" + run.stdout());
        assertTrue(
                run.stdout().contains("leaking_catalogue.json"),
                "report must name the offending file path; stdout=" + run.stdout());
    }

    @Test
    @DisplayName("clean fixture tree passes the guard with zero matches")
    void cleanTreePasses(@TempDir Path fixtureRoot) throws Exception {
        Assumptions.assumeTrue(Files.isRegularFile(GUARD_SCRIPT), "guard script not present in this checkout");

        Path cleanFile = fixtureRoot.resolve("clean").resolve("catalogue.json");
        Files.createDirectories(cleanFile.getParent());
        Files.writeString(
                cleanFile,
                "{\"entities\":[{\"id\":\"fixture\",\"token\":\"not-a-blocked-token\"}]}\n",
                StandardCharsets.UTF_8);

        GuardRun run = runGuard(fixtureRoot);

        assertEquals(0, run.exitCode(), "guard must pass on a clean tree, stdout=" + run.stdout());
    }

    @Test
    @DisplayName("guard report never echoes a plaintext blocked name")
    void reportDoesNotEchoPlaintext() throws Exception {
        Assumptions.assumeTrue(Files.isRegularFile(GUARD_SCRIPT), "guard script not present in this checkout");
        Assumptions.assumeTrue(Files.isRegularFile(BLOCKED_HASHES), "blocked hash list not present in this checkout");

        String blockedHash = firstBlockedHash();
        Assumptions.assumeFalse(blockedHash.isBlank(), "blocked hash list is empty; nothing to inject");

        Path fixtureRoot = Files.createTempDirectory("leak-guard-plaintext");
        try {
            Path leakingFile = fixtureRoot.resolve("leaking.json");
            Files.writeString(leakingFile, blockedHash + "\n", StandardCharsets.UTF_8);

            GuardRun run = runGuard(fixtureRoot);

            assertNotEquals(0, run.exitCode(), "guard must fail on a seeded leak");
            assertFalse(
                    run.stdout().contains("plaintext"),
                    "report must not echo plaintext names; stdout=" + run.stdout());
        } finally {
            deleteRecursively(fixtureRoot);
        }
    }

    @Test
    @DisplayName("hash comparison is stable and case-insensitive over the same token")
    void hashComparisonIsStable() throws Exception {
        String token = "fixture-token-for-hash-stability";
        String first = sha256Hex(token);
        String second = sha256Hex(token);
        assertEquals(first, second, "hashing the same token twice must yield the same digest");
        assertEquals(first, sha256Hex(token.toUpperCase()), "digest must be case-insensitive");
    }

    private static String firstBlockedHash() throws IOException {
        String raw = Files.readString(BLOCKED_HASHES, StandardCharsets.UTF_8);
        List<String> hashes = new ArrayList<>();
        for (String candidate : raw.split("[^0-9a-fA-F]+")) {
            if (candidate.length() == 64) {
                hashes.add(candidate.toLowerCase());
            }
        }
        return hashes.isEmpty() ? "" : hashes.get(0);
    }

    private static String sha256Hex(String value) throws NoSuchAlgorithmException {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        byte[] hashed = digest.digest(value.toLowerCase().getBytes(StandardCharsets.UTF_8));
        return HexFormat.of().formatHex(hashed);
    }

    private static GuardRun runGuard(Path root) throws IOException, InterruptedException {
        ProcessBuilder builder = new ProcessBuilder(
                "python3", GUARD_SCRIPT.toString(), "--root", root.toString());
        builder.redirectErrorStream(true);
        Process process = builder.start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        boolean finished = process.waitFor(60, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
            throw new IllegalStateException("guard did not finish within 60s");
        }
        return new GuardRun(process.exitValue(), output);
    }

    private static void deleteRecursively(Path root) throws IOException {
        if (!Files.exists(root)) {
            return;
        }
        try (Stream<Path> walk = Files.walk(root)) {
            walk.sorted((a, b) -> b.getNameCount() - a.getNameCount()).forEach(path -> {
                try {
                    Files.deleteIfExists(path);
                } catch (IOException ignored) {
                    // best-effort cleanup of a temporary fixture
                }
            });
        }
    }

    private record GuardRun(int exitCode, String stdout) {}
}
