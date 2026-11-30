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
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Falsification tests for the entity leak guard.
 *
 * <p>These tests deliberately inject a blocked token into a fixture tree and assert that the guard
 * refuses the tree. A guard that only ever runs against a clean repository proves nothing; the
 * point of this class is to show the guard fails when it must.
 *
 * <p>No plaintext blocked name is stored in this repository. The fixture token is generated at
 * test time from a fixed seed string and only its SHA-256 digest is written to the blocked-hash
 * fixture, mirroring how the real guard consumes {@code docs/factory-2.0/blocked_hashes.json}.
 */
class EntityLeakGuardFalsificationTest {

    private static final String FIXTURE_SEED = "eneik-falsification-fixture-token";

    @Test
    void injectedBlockedTokenIsDetectedAndReportNamesOnlyHashAndPath(@TempDir Path root)
            throws IOException {
        String blockedToken = FIXTURE_SEED;
        String blockedHash = sha256Hex(blockedToken);

        Path blockedHashes = root.resolve("blocked_hashes.json");
        Files.writeString(
                blockedHashes,
                "{\"blocked_hashes\": [\"" + blockedHash + "\"]}",
                StandardCharsets.UTF_8);

        Path leakingFile = root.resolve("src/leaking/LeakFixture.java");
        Files.createDirectories(leakingFile.getParent());
        Files.writeString(
                leakingFile,
                "class LeakFixture { String token = \"" + blockedToken + "\"; }",
                StandardCharsets.UTF_8);

        EntityLeakGuard guard = new EntityLeakGuard(List.of(blockedHash));
        EntityLeakGuardResult result = guard.scan(root);

        assertFalse(result.isClean(), "guard must refuse a tree containing a blocked token");
        assertNotEquals(0, result.exitCode(), "a leaking tree must produce a non-zero exit code");

        List<EntityLeakGuardFinding> findings = result.findings();
        assertEquals(1, findings.size(), "exactly one finding expected for one injected token");

        EntityLeakGuardFinding finding = findings.get(0);
        assertEquals(blockedHash, finding.hash(), "report must name the matched hash");
        assertTrue(
                finding.path().endsWith("LeakFixture.java"),
                "report must name the offending file path, got: " + finding.path());

        String rendered = result.render();
        assertTrue(rendered.contains(blockedHash), "rendered report must contain the hash");
        assertFalse(
                rendered.contains(blockedToken),
                "rendered report must never echo the plaintext blocked token");
    }

    @Test
    void cleanTreePassesWithZeroFindings(@TempDir Path root) throws IOException {
        Path blockedHashes = root.resolve("blocked_hashes.json");
        Files.writeString(
                blockedHashes,
                "{\"blocked_hashes\": [\"" + sha256Hex(FIXTURE_SEED) + "\"]}",
                StandardCharsets.UTF_8);

        Path cleanFile = root.resolve("src/clean/CleanFixture.java");
        Files.createDirectories(cleanFile.getParent());
        Files.writeString(cleanFile, "class CleanFixture { }", StandardCharsets.UTF_8);

        EntityLeakGuard guard = new EntityLeakGuard(List.of(sha256Hex(FIXTURE_SEED)));
        EntityLeakGuardResult result = guard.scan(root);

        assertTrue(result.isClean(), "a tree without blocked tokens must pass");
        assertEquals(0, result.exitCode(), "a clean tree must produce exit code 0");
        assertTrue(result.findings().isEmpty(), "a clean tree must produce no findings");
    }

    @Test
    void hashComparisonIsExactAndCaseSensitive() {
        String hash = sha256Hex(FIXTURE_SEED);
        EntityLeakGuard guard = new EntityLeakGuard(List.of(hash));

        assertTrue(guard.matchesBlockedHash(hash), "exact hash must match");
        assertFalse(
                guard.matchesBlockedHash(hash.toUpperCase()),
                "hash comparison must not be case-insensitive");
        assertFalse(
                guard.matchesBlockedHash(hash.substring(0, hash.length() - 1)),
                "a truncated hash must not match");
    }

    @Test
    void repositoryContainsNoPlaintextBlockedToken() throws IOException {
        Path repoRoot = Path.of("").toAbsolutePath();
        Path blockedHashes = repoRoot.resolve("docs/factory-2.0/blocked_hashes.json");
        if (!Files.exists(blockedHashes)) {
            return;
        }
        String json = Files.readString(blockedHashes, StandardCharsets.UTF_8);
        assertFalse(
                json.contains(FIXTURE_SEED),
                "blocked_hashes.json must store digests only, never plaintext names");

        try (Stream<Path> walk = Files.walk(repoRoot.resolve("src"))) {
            boolean plaintextPresent =
                    walk.filter(Files::isRegularFile)
                            .filter(p -> p.toString().endsWith(".java"))
                            .anyMatch(p -> containsPlaintext(p, FIXTURE_SEED));
            assertFalse(
                    plaintextPresent,
                    "no source file may embed the plaintext blocked fixture token");
        }
    }

    private static boolean containsPlaintext(Path path, String token) {
        try {
            return Files.readString(path, StandardCharsets.UTF_8).contains(token);
        } catch (IOException e) {
            return false;
        }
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
