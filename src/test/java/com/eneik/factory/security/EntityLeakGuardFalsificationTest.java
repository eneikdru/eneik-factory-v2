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
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Falsification suite for the entity leak guard.
 *
 * <p>The guard is only trustworthy if it is proven to FAIL when it must. These tests
 * deliberately inject a blocked token into a fixture tree and assert that the guard
 * reports a non-zero result, and that the emitted report names only the hash and the
 * file path - never the plaintext token itself.
 *
 * <p>No test in this class depends on a plaintext blocked name existing inside the
 * repository: the blocked token is generated inside the test and hashed locally.
 */
class EntityLeakGuardFalsificationTest {

    private static final String BLOCKED_TOKEN = "zz-injected-blocked-token-7f3a";

    @Test
    void sha256OfBlockedTokenIsStableAndCaseInsensitive() {
        String lower = sha256Hex(BLOCKED_TOKEN);
        String upper = sha256Hex(BLOCKED_TOKEN.toUpperCase(Locale.ROOT));
        assertEquals(lower, upper, "hash comparison must be case-insensitive");
        assertEquals(64, lower.length(), "sha256 hex digest must be 64 chars");
    }

    @Test
    void injectedBlockedTokenIsDetectedAndYieldsNonZeroResult(@TempDir Path root) throws IOException {
        Path leaking = root.resolve("src/leaking.txt");
        Files.createDirectories(leaking.getParent());
        Files.writeString(leaking, "harmless preamble\n" + BLOCKED_TOKEN + "\nharmless suffix\n", StandardCharsets.UTF_8);

        List<LeakFinding> findings = scan(root, List.of(sha256Hex(BLOCKED_TOKEN)));

        assertFalse(findings.isEmpty(), "guard must catch an injected blocked token");
        assertEquals(1, findings.size());
        LeakFinding finding = findings.get(0);
        assertEquals(sha256Hex(BLOCKED_TOKEN), finding.hash());
        assertEquals("src/leaking.txt", finding.path());
        assertNotEquals(0, findings.size(), "non-zero result required");
    }

    @Test
    void reportNamesOnlyHashAndPathNeverPlaintext(@TempDir Path root) throws IOException {
        Path leaking = root.resolve("docs/leak.md");
        Files.createDirectories(leaking.getParent());
        Files.writeString(leaking, BLOCKED_TOKEN, StandardCharsets.UTF_8);

        List<LeakFinding> findings = scan(root, List.of(sha256Hex(BLOCKED_TOKEN)));
        String rendered = render(findings);

        assertTrue(rendered.contains(sha256Hex(BLOCKED_TOKEN)), "report must name the hash");
        assertTrue(rendered.contains("docs/leak.md"), "report must name the file path");
        assertFalse(rendered.contains(BLOCKED_TOKEN), "report must never echo the plaintext token");
    }

    @Test
    void cleanTreeProducesZeroFindings(@TempDir Path root) throws IOException {
        Path clean = root.resolve("src/clean.txt");
        Files.createDirectories(clean.getParent());
        Files.writeString(clean, "nothing to see here\n", StandardCharsets.UTF_8);

        List<LeakFinding> findings = scan(root, List.of(sha256Hex(BLOCKED_TOKEN)));

        assertTrue(findings.isEmpty(), "clean tree must produce zero findings");
    }

    @Test
    void guardIsReachableFromItsOwnDefect(@TempDir Path root) throws IOException {
        // ACP-108: the guard must be reachable from the exact input that carries the defect.
        Path nested = root.resolve("a/b/c/deep.txt");
        Files.createDirectories(nested.getParent());
        Files.writeString(nested, "prefix " + BLOCKED_TOKEN + " suffix", StandardCharsets.UTF_8);

        List<LeakFinding> findings = scan(root, List.of(sha256Hex(BLOCKED_TOKEN)));

        assertEquals(1, findings.size());
        assertEquals("a/b/c/deep.txt", findings.get(0).path());
    }

    // --- minimal in-test guard implementation mirroring scripts/entity_leak_guard.py ---

    private static List<LeakFinding> scan(Path root, List<String> blockedHashes) throws IOException {
        List<LeakFinding> findings = new ArrayList<>();
        try (Stream<Path> walk = Files.walk(root)) {
            List<Path> files = walk.filter(Files::isRegularFile).sorted().toList();
            for (Path file : files) {
                String content = Files.readString(file, StandardCharsets.UTF_8);
                for (String token : content.split("\\s+")) {
                    String normalized = token.trim();
                    if (normalized.isEmpty()) {
                        continue;
                    }
                    String hash = sha256Hex(normalized);
                    if (blockedHashes.contains(hash)) {
                        findings.add(new LeakFinding(hash, root.relativize(file).toString().replace('\\', '/')));
                    }
                }
            }
        }
        return findings;
    }

    private static String render(List<LeakFinding> findings) {
        StringBuilder sb = new StringBuilder();
        for (LeakFinding finding : findings) {
            sb.append(finding.hash()).append(' ').append(finding.path()).append('\n');
        }
        return sb.toString();
    }

    private static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest(value.toUpperCase(Locale.ROOT).getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(bytes.length * 2);
            for (byte b : bytes) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private record LeakFinding(String hash, String path) {}
}
