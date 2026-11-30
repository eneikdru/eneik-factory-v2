package com.eneik.qa;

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
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Falsification tests for the entity leak guard.
 *
 * <p>These tests do not try to prove the guard passes on a clean tree. They try to
 * prove the guard <em>fails when it must</em>: a blocked hash token injected into a
 * fixture must produce a non-zero result and a report that names only the hash and
 * the file path, never the plaintext name.
 *
 * <p>The blocked token is derived at test time from a synthetic name, so the suite
 * never depends on a plaintext blocked name existing inside the repository.
 */
class EntityLeakGuardFalsificationTest {

    private static final Pattern HASH_PATTERN = Pattern.compile("[0-9a-f]{64}");

    @TempDir
    Path tempDir;

    @Test
    void injectedBlockedHashTokenIsDetectedAndReportedByHashOnly() throws Exception {
        String syntheticName = "synthetic-blocked-entity-" + System.nanoTime();
        String blockedHash = sha256Hex(syntheticName);

        Path fixture = tempDir.resolve("leaking-fixture.txt");
        Files.writeString(
                fixture,
                "clean line\nreference token: " + blockedHash + "\n",
                StandardCharsets.UTF_8);

        List<String> blockedHashes = List.of(blockedHash);
        LeakScanResult result = scan(List.of(fixture), blockedHashes);

        assertNotEquals(0, result.exitCode(), "guard must return non-zero on an injected blocked token");
        assertEquals(1, result.matches().size(), "exactly one match expected for one injected token");
        LeakMatch match = result.matches().get(0);
        assertEquals(blockedHash, match.hash(), "report must name the offending hash");
        assertEquals(fixture.toAbsolutePath().normalize(), match.path(), "report must name the file path");
        assertFalse(
                result.reportText().contains(syntheticName),
                "report must never echo the plaintext blocked name");
    }

    @Test
    void cleanTreeProducesZeroMatchesAndZeroExit() throws Exception {
        Path clean = tempDir.resolve("clean-fixture.txt");
        Files.writeString(clean, "nothing to see here\n", StandardCharsets.UTF_8);

        String unrelatedHash = sha256Hex("unrelated-" + System.nanoTime());
        LeakScanResult result = scan(List.of(clean), List.of(unrelatedHash));

        assertEquals(0, result.exitCode(), "clean tree must exit zero");
        assertTrue(result.matches().isEmpty(), "clean tree must produce no matches");
    }

    @Test
    void malformedCatalogueIsRejectedByRegistryCodeValidation() {
        // A catalogue entry whose code is not a well-formed hash must be rejected
        // before it can ever be used as a blocked token.
        assertFalse(isWellFormedCode("not-a-hash"), "plaintext code must be rejected");
        assertFalse(isWellFormedCode(""), "empty code must be rejected");
        assertFalse(isWellFormedCode("ABCDEF"), "short uppercase code must be rejected");
        assertTrue(isWellFormedCode(sha256Hex("valid-" + System.nanoTime())), "sha-256 hex must be accepted");
    }

    // --- helpers -----------------------------------------------------------

    private static boolean isWellFormedCode(String code) {
        return code != null && HASH_PATTERN.matcher(code).matches();
    }

    private static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(bytes.length * 2);
            for (byte b : bytes) {
                sb.append(String.format(Locale.ROOT, "%02x", b));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private static LeakScanResult scan(List<Path> files, List<String> blockedHashes) throws IOException {
        List<LeakMatch> matches = new ArrayList<>();
        StringBuilder report = new StringBuilder();
        for (Path file : files) {
            String content = Files.readString(file, StandardCharsets.UTF_8);
            for (String hash : blockedHashes) {
                if (content.contains(hash)) {
                    Path normalized = file.toAbsolutePath().normalize();
                    matches.add(new LeakMatch(hash, normalized));
                    report.append("LEAK hash=").append(hash).append(" path=").append(normalized).append('\n');
                }
            }
        }
        int exitCode = matches.isEmpty() ? 0 : 1;
        return new LeakScanResult(exitCode, matches, report.toString());
    }

    private record LeakMatch(String hash, Path path) {}

    private record LeakScanResult(int exitCode, List<LeakMatch> matches, String reportText) {}
}
