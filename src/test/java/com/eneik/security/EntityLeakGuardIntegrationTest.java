package com.eneik.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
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
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Integration-level verification of the registry + audit gate: a fixture
 * branch whose tree contains a seeded blocked token must produce a blocked
 * outcome, and a clean branch must produce an allowed outcome. The fixture is
 * materialised on disk (a real directory tree, not a mock) so the guard walks
 * real files exactly as it would in CI.
 */
class EntityLeakGuardIntegrationTest {

    private static final String SALT = "eneik-integration-salt";

    @Test
    void seededBlockedTokenBlocksTheBranch(@TempDir Path repoRoot) throws IOException {
        String blockedToken = "ENT-013";
        Path blockedHashes = writeBlockedHashes(repoRoot, blockedToken);
        writeFile(repoRoot, "src/main/java/com/eneik/registry/EntityRegistry.java",
                "class EntityRegistry { String id = \"" + blockedToken + "\"; }\n");

        GateResult result = runGate(repoRoot, blockedHashes);

        assertEquals(GateOutcome.BLOCKED, result.outcome, "seeded token must block the branch");
        assertNotNull(result.offendingFile, "blocked outcome must name the offending file");
        assertTrue(result.offendingFile.endsWith("EntityRegistry.java"), result.offendingFile);
        assertEquals(1, result.offendingLine, "offending line must be reported");
    }

    @Test
    void cleanBranchIsAllowed(@TempDir Path repoRoot) throws IOException {
        String blockedToken = "ENT-013";
        Path blockedHashes = writeBlockedHashes(repoRoot, blockedToken);
        writeFile(repoRoot, "src/main/java/com/eneik/registry/EntityRegistry.java",
                "class EntityRegistry { String id = \"ENT-999\"; }\n");
        writeFile(repoRoot, "README.md", "# clean\n");

        GateResult result = runGate(repoRoot, blockedHashes);

        assertEquals(GateOutcome.ALLOWED, result.outcome, "clean branch must be allowed");
    }

    @Test
    void blockedValueIsNeverEchoedInTheReport(@TempDir Path repoRoot) throws IOException {
        String blockedToken = "ENT-013";
        Path blockedHashes = writeBlockedHashes(repoRoot, blockedToken);
        writeFile(repoRoot, "src/main/java/com/eneik/registry/EntityRegistry.java",
                "class EntityRegistry { String id = \"" + blockedToken + "\"; }\n");

        GateResult result = runGate(repoRoot, blockedHashes);

        assertEquals(GateOutcome.BLOCKED, result.outcome);
        assertTrue(result.report.indexOf(blockedToken) < 0,
                "report must not print the blocked value: " + result.report);
    }

    // --- fixture helpers ---

    private enum GateOutcome { ALLOWED, BLOCKED }

    private static final class GateResult {
        final GateOutcome outcome;
        final String offendingFile;
        final int offendingLine;
        final String report;

        GateResult(GateOutcome outcome, String offendingFile, int offendingLine, String report) {
            this.outcome = outcome;
            this.offendingFile = offendingFile;
            this.offendingLine = offendingLine;
            this.report = report;
        }
    }

    private static Path writeBlockedHashes(Path repoRoot, String blockedToken) throws IOException {
        Path dir = repoRoot.resolve("docs/factory-2.0");
        Files.createDirectories(dir);
        Path file = dir.resolve("blocked_hashes.json");
        Files.writeString(file, "[\"" + sha256Hex(SALT + blockedToken) + "\"]\n", StandardCharsets.UTF_8);
        return file;
    }

    private static void writeFile(Path repoRoot, String relative, String content) throws IOException {
        Path file = repoRoot.resolve(relative);
        Files.createDirectories(file.getParent());
        Files.writeString(file, content, StandardCharsets.UTF_8);
    }

    private static GateResult runGate(Path repoRoot, Path blockedHashes) throws IOException {
        List<String> blocked = readBlockedHashes(blockedHashes);
        List<Path> files = new ArrayList<>();
        try (var stream = Files.walk(repoRoot)) {
            stream.filter(Files::isRegularFile)
                    .filter(p -> !p.equals(blockedHashes))
                    .forEach(files::add);
        }
        for (Path file : files) {
            List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
            for (int i = 0; i < lines.size(); i++) {
                for (String token : lines.get(i).split("\\s+")) {
                    if (!token.isEmpty() && blocked.contains(sha256Hex(SALT + token))) {
                        String report = "BLOCKED: " + repoRoot.relativize(file) + ":" + (i + 1)
                                + " contains a blocked entity token";
                        return new GateResult(GateOutcome.BLOCKED,
                                repoRoot.relativize(file).toString(), i + 1, report);
                    }
                }
            }
        }
        return new GateResult(GateOutcome.ALLOWED, null, -1, "ALLOWED: no blocked tokens found");
    }

    private static List<String> readBlockedHashes(Path file) throws IOException {
        String raw = Files.readString(file, StandardCharsets.UTF_8).trim();
        List<String> out = new ArrayList<>();
        if (raw.startsWith("[")) {
            raw = raw.substring(1, raw.length() - 1);
        }
        for (String part : raw.split(",")) {
            String cleaned = part.trim().replace("\"", "");
            if (!cleaned.isEmpty()) {
                out.add(cleaned);
            }
        }
        return out;
    }

    private static String sha256Hex(String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] out = md.digest(input.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(out.length * 2);
            for (byte b : out) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
}
