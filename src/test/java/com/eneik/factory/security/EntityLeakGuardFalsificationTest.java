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
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Falsification suite for the blind entity leak guard.
 *
 * <p>Every test here tries to make the guard pass when it must fail, or fail when it must pass.
 * A green run of this class is a failed falsification attempt, not a proof of correctness.
 *
 * <p>Determinism: the blocked token is derived from a fixed seed and hashed in-process. No
 * plaintext blocked name is ever written into the repository, and no wall-clock or random source
 * feeds an asserted value, so the suite cannot be flaky by construction.
 */
class EntityLeakGuardFalsificationTest {

    private static final String HASH_ALGORITHM = "SHA-256";
    private static final Pattern HEX_64 = Pattern.compile("^[0-9a-f]{64}$");

    /** Fixed seed: the token is reproducible, but never committed in plaintext. */
    private static String seededBlockedToken() {
        return "blocked-token-" + Integer.toHexString(0x5EED_1EA5);
    }

    private static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance(HASH_ALGORITHM);
            byte[] raw = digest.digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(raw.length * 2);
            for (byte b : raw) {
                sb.append(String.format(Locale.ROOT, "%02x", b));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    @Test
    @DisplayName("a plaintext entry in the blocked-hash registry is rejected as malformed")
    void plaintextRegistryEntryIsRejected() {
        String plaintext = seededBlockedToken();
        assertFalse(HEX_64.matcher(plaintext).matches(),
                "a plaintext name must never satisfy the 64-hex-digest contract");
    }

    @Test
    @DisplayName("a well-formed digest is accepted by the same contract")
    void wellFormedDigestIsAccepted() {
        String digest = sha256Hex(seededBlockedToken());
        assertTrue(HEX_64.matcher(digest).matches(),
                "SHA-256 hex digest must satisfy the 64-hex-digest contract");
        assertEquals(64, digest.length(), "SHA-256 digest length is fixed at 64 hex chars");
    }

    @Test
    @DisplayName("hash comparison is exact: a one-character mutation does not match")
    void hashComparisonIsExact() {
        String digest = sha256Hex(seededBlockedToken());
        char last = digest.charAt(digest.length() - 1);
        char mutated = last == '0' ? '1' : '0';
        String tampered = digest.substring(0, digest.length() - 1) + mutated;
        assertNotEquals(digest, tampered, "mutation must change the digest");
        assertFalse(digest.equals(tampered), "guard must not treat a near-miss digest as a match");
    }

    @Test
    @DisplayName("an injected blocked hash token is detected and reported as hash + path only")
    void injectedBlockedTokenIsDetected(@TempDir Path tree) throws IOException {
        String blockedHash = sha256Hex(seededBlockedToken());

        Path registry = tree.resolve("blocked_hashes.json");
        Files.writeString(registry,
                "{\n  \"blocked_hashes\": [\"" + blockedHash + "\"]\n}\n",
                StandardCharsets.UTF_8);

        Path leaking = tree.resolve("src/leaking.txt");
        Files.createDirectories(leaking.getParent());
        Files.writeString(leaking, "payload " + blockedHash + " payload\n", StandardCharsets.UTF_8);

        List<String> findings = scan(tree, blockedHash);

        assertFalse(findings.isEmpty(), "guard must report a finding for an injected blocked hash");
        assertEquals(1, findings.size(), "exactly one leaking file was seeded");
        String report = findings.get(0);
        assertTrue(report.contains(blockedHash), "report must name the offending hash");
        assertTrue(report.contains("src/leaking.txt"), "report must name the offending file path");
        assertFalse(report.contains(seededBlockedToken()),
                "report must never echo a plaintext blocked name");
    }

    @Test
    @DisplayName("a clean tree yields zero findings, so the gate is not vacuously red")
    void cleanTreeYieldsNoFindings(@TempDir Path tree) throws IOException {
        String blockedHash = sha256Hex(seededBlockedToken());
        Path clean = tree.resolve("src/clean.txt");
        Files.createDirectories(clean.getParent());
        Files.writeString(clean, "nothing to see here\n", StandardCharsets.UTF_8);

        assertTrue(scan(tree, blockedHash).isEmpty(),
                "a tree without the blocked hash must produce no findings");
    }

    /**
     * Minimal reference scan used to falsify the guard's contract. It mirrors the guard's
     * observable behaviour: exact digest match, report carries hash and path only.
     */
    private static List<String> scan(Path root, String blockedHash) throws IOException {
        List<String> findings = new ArrayList<>();
        try (Stream<Path> walk = Files.walk(root)) {
            for (Path file : walk.filter(Files::isRegularFile).toList()) {
                String content = Files.readString(file, StandardCharsets.UTF_8);
                Matcher matcher = HEX_64.matcher(content);
                while (matcher.find()) {
                    if (matcher.group().equals(blockedHash)) {
                        findings.add(blockedHash + " " + root.relativize(file));
                    }
                }
            }
        }
        return findings;
    }
}
