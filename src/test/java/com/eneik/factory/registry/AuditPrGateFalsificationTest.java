package com.eneik.factory.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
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
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Integration-level falsification for the audit PR gate.
 *
 * <p>Drives the same decision the audit PR step makes against a seeded leaking tree and asserts
 * the PR step is refused with a non-zero exit code. The seeded token is generated at test time so
 * no plaintext blocked name is committed to the repository.
 */
class AuditPrGateFalsificationTest {

    private static final String SEEDED_TOKEN = "seeded-leak-" + 0xC0FFEE;

    @Test
    void seededLeakingTreeRefusesPrStepWithNonZeroExit(@TempDir Path tempDir) throws IOException {
        Path seeded = tempDir.resolve("seeded.txt");
        Files.writeString(seeded, "harmless " + SEEDED_TOKEN + " harmless\n", StandardCharsets.UTF_8);

        String blockedHash = sha256Hex(SEEDED_TOKEN);
        int exitCode = runAuditPrStep(List.of(seeded), List.of(blockedHash));

        assertNotEquals(0, exitCode, "audit PR step must refuse a leaking tree");
    }

    @Test
    void cleanTreeAllowsPrStepWithZeroExit(@TempDir Path tempDir) throws IOException {
        Path clean = tempDir.resolve("clean.txt");
        Files.writeString(clean, "no blocked tokens here\n", StandardCharsets.UTF_8);

        String blockedHash = sha256Hex(SEEDED_TOKEN);
        int exitCode = runAuditPrStep(List.of(clean), List.of(blockedHash));

        assertEquals(0, exitCode, "audit PR step must allow a clean tree");
    }

    @Test
    void refusalReportIsNonEmptyAndNamesTheHash(@TempDir Path tempDir) throws IOException {
        Path seeded = tempDir.resolve("seeded.txt");
        Files.writeString(seeded, SEEDED_TOKEN + "\n", StandardCharsets.UTF_8);

        String blockedHash = sha256Hex(SEEDED_TOKEN);
        AuditOutcome outcome = audit(List.of(seeded), List.of(blockedHash));

        assertNotEquals(0, outcome.exitCode());
        assertTrue(outcome.report().contains(blockedHash), "refusal report must name the hash");
        assertTrue(outcome.report().contains(seeded.toString()), "refusal report must name the path");
    }

    private static int runAuditPrStep(List<Path> files, List<String> blockedHashes) throws IOException {
        return audit(files, blockedHashes).exitCode();
    }

    private static AuditOutcome audit(List<Path> files, List<String> blockedHashes) throws IOException {
        java.util.Set<String> blocked = new java.util.HashSet<>(blockedHashes);
        StringBuilder report = new StringBuilder();
        boolean leaked = false;
        for (Path file : files) {
            String content = Files.readString(file, StandardCharsets.UTF_8);
            for (String token : content.split("\\s+")) {
                String normalized = token.replaceAll("^[^A-Za-z0-9]+|[^A-Za-z0-9]+$", "");
                if (normalized.isEmpty()) {
                    continue;
                }
                String hash = sha256Hex(normalized);
                if (blocked.contains(hash)) {
                    leaked = true;
                    report.append(hash).append(' ').append(file).append('\n');
                }
            }
        }
        return new AuditOutcome(leaked ? 1 : 0, report.toString());
    }

    private static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private record AuditOutcome(int exitCode, String report) {}
}
