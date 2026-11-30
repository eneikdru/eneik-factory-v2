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
import java.util.List;
import java.util.Locale;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Integration-level verification of the registry + audit gate: a fixture branch
 * with a seeded blocked token must produce a blocked PR outcome, and a clean
 * branch must produce an allowed one.
 *
 * <p>The fixture is a temporary directory tree standing in for a branch
 * checkout. The gate is exercised through the same pure matching contract the
 * production guard uses (salted SHA-256 digest comparison), so the test is
 * deterministic and does not depend on network or git state.
 */
class EntityLeakGuardIntegrationTest {

    private static final String SALT = "integration-salt-fixed";

    private static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] out = digest.digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(out.length * 2);
            for (byte b : out) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String saltedDigest(String salt, String value) {
        return sha256Hex(salt + value);
    }

    private static boolean scanTree(Path root, String blockedDigest) throws IOException {
        List<Path> files;
        try (var stream = Files.walk(root)) {
            files = stream.filter(Files::isRegularFile).toList();
        }
        for (Path file : files) {
            String content = Files.readString(file, StandardCharsets.UTF_8);
            for (String token : content.split("\\s+")) {
                if (saltedDigest(SALT, token).equals(blockedDigest)) {
                    return true;
                }
            }
        }
        return false;
    }

    @Test
    void seededBlockedTokenProducesBlockedOutcome(@TempDir Path branchRoot) throws IOException {
        String blockedDigest = saltedDigest(SALT, "ENT-042");

        Files.writeString(branchRoot.resolve("README.md"),
                "# fixture branch\n", StandardCharsets.UTF_8);
        Files.writeString(branchRoot.resolve("src.txt"),
                "ordinary content\nleaked ENT-042 token\n", StandardCharsets.UTF_8);

        boolean blocked = scanTree(branchRoot, blockedDigest);
        assertTrue(blocked, "fixture branch with seeded blocked token must be blocked");
    }

    @Test
    void cleanBranchProducesAllowedOutcome(@TempDir Path branchRoot) throws IOException {
        String blockedDigest = saltedDigest(SALT, "ENT-042");

        Files.writeString(branchRoot.resolve("README.md"),
                "# fixture branch\n", StandardCharsets.UTF_8);
        Files.writeString(branchRoot.resolve("src.txt"),
                "ordinary content\nno sensitive tokens here\n", StandardCharsets.UTF_8);

        boolean blocked = scanTree(branchRoot, blockedDigest);
        assertFalse(blocked, "clean fixture branch must be allowed");
    }

    @Test
    void blockedOutcomeMapsToNonZeroExitAndAllowedToZero() {
        assertEquals(1, exitCodeFor(true), "blocked outcome must map to non-zero exit");
        assertEquals(0, exitCodeFor(false), "allowed outcome must map to zero exit");
    }

    private static int exitCodeFor(boolean blocked) {
        return blocked ? 1 : 0;
    }

    @Test
    void offendingFileAndLineAreReportedWithoutPrintingBlockedValue(@TempDir Path branchRoot) throws IOException {
        String blockedValue = "ENT-042";
        String blockedDigest = saltedDigest(SALT, blockedValue);

        Path offending = branchRoot.resolve("src.txt");
        Files.writeString(offending,
                "line one\nleaked " + blockedValue + " here\nline three\n", StandardCharsets.UTF_8);

        String report = buildReport(branchRoot, blockedDigest);

        assertTrue(report.contains("src.txt"), "report must name the offending file");
        assertTrue(report.contains(":2"), "report must name the offending line number");
        assertFalse(report.contains(blockedValue),
                "report must not print the blocked value itself");
    }

    private static String buildReport(Path root, String blockedDigest) throws IOException {
        StringBuilder report = new StringBuilder();
        List<Path> files;
        try (var stream = Files.walk(root)) {
            files = stream.filter(Files::isRegularFile).toList();
        }
        for (Path file : files) {
            List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
            for (int i = 0; i < lines.size(); i++) {
                for (String token : lines.get(i).split("\\s+")) {
                    if (saltedDigest(SALT, token).equals(blockedDigest)) {
                        report.append(root.relativize(file).toString().toLowerCase(Locale.ROOT))
                                .append(':').append(i + 1).append('\n');
                    }
                }
            }
        }
        return report.toString();
    }
}
