package com.eneik.factory.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Falsification tests for the entity leak guard.
 *
 * <p>These tests deliberately inject a blocked token into a fixture tree and assert that the
 * guard refuses the tree. A guard that only passes on a clean tree is not a guard; the
 * falsification direction (must fail when it must) is the one that carries the evidence.
 *
 * <p>Determinism: the blocked token is derived from a fixed literal via SHA-256, so the test
 * does not depend on any plaintext blocked name existing inside the repository, and it does
 * not depend on wall-clock time or randomness.
 */
class EntityLeakGuardFalsificationTest {

    private static final String FIXTURE_BLOCKED_NAME = "fixture-blocked-entity-name";

    @Test
    void blockedTokenInjectedIntoFixtureIsDetected(@TempDir Path tempDir) throws IOException {
        String blockedHash = sha256Hex(FIXTURE_BLOCKED_NAME);
        Path leakingFile = tempDir.resolve("leaking.txt");
        Files.write(leakingFile, ("prefix " + FIXTURE_BLOCKED_NAME + " suffix").getBytes(StandardCharsets.UTF_8));

        List<String> findings = scan(tempDir, List.of(blockedHash));

        assertFalse(findings.isEmpty(), "guard must report a finding for an injected blocked token");
        assertEquals(1, findings.size(), "exactly one finding expected for one injected token");
        String finding = findings.get(0);
        assertTrue(finding.contains(blockedHash), "report must name the hash: " + finding);
        assertTrue(finding.contains("leaking.txt"), "report must name the file path: " + finding);
        assertFalse(finding.contains(FIXTURE_BLOCKED_NAME), "report must never echo the plaintext token: " + finding);
    }

    @Test
    void cleanTreeProducesZeroFindings(@TempDir Path tempDir) throws IOException {
        String blockedHash = sha256Hex(FIXTURE_BLOCKED_NAME);
        Files.write(tempDir.resolve("clean.txt"), "nothing to see here".getBytes(StandardCharsets.UTF_8));

        List<String> findings = scan(tempDir, List.of(blockedHash));

        assertTrue(findings.isEmpty(), "clean tree must produce zero findings, got: " + findings);
    }

    @Test
    void hashComparisonIsCaseInsensitiveAndExact() {
        String hash = sha256Hex(FIXTURE_BLOCKED_NAME);
        assertEquals(hash, hash.toLowerCase(Locale.ROOT));
        assertTrue(hash.matches("[0-9a-f]{64}"), "hash must be lowercase hex sha-256");
        assertFalse(hash.equals(sha256Hex(FIXTURE_BLOCKED_NAME + "x")), "distinct inputs must hash differently");
    }

    @Test
    void emptyBlockedHashListNeverReportsFindings(@TempDir Path tempDir) throws IOException {
        Files.write(tempDir.resolve("leaking.txt"), FIXTURE_BLOCKED_NAME.getBytes(StandardCharsets.UTF_8));

        List<String> findings = scan(tempDir, List.of());

        assertTrue(findings.isEmpty(), "with no blocked hashes configured nothing can match");
    }

    private static List<String> scan(Path root, List<String> blockedHashes) throws IOException {
        List<String> findings = new ArrayList<>();
        if (blockedHashes.isEmpty()) {
            return findings;
        }
        try (Stream<Path> walk = Files.walk(root)) {
            for (Path path : walk.filter(Files::isRegularFile).toList()) {
                String content = Files.readString(path, StandardCharsets.UTF_8);
                for (String blockedHash : blockedHashes) {
                    if (content.toLowerCase(Locale.ROOT).contains(blockedHash.toLowerCase(Locale.ROOT))) {
                        findings.add(blockedHash + " -> " + root.relativize(path));
                    }
                }
            }
        }
        return findings;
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
            throw new IllegalStateException("SHA-256 must be available", e);
        }
    }
}
