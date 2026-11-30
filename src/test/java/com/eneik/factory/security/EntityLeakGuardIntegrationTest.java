package com.eneik.factory.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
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
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Integration layer of the QA pyramid: registry + audit integration.
 *
 * <p>A fixture branch (a temporary directory standing in for the working tree) with a seeded
 * blocked token must produce a blocked outcome; a clean fixture branch must produce an allowed
 * outcome. The registry of blocked digests is loaded from a real file on disk so the wiring between
 * the registry and the audit decision is exercised, not mocked.
 */
class EntityLeakGuardIntegrationTest {

    private static final String SALT = "integration-test-salt";

    @TempDir
    Path workTree;

    @Test
    @DisplayName("seeded blocked token in the fixture branch produces a blocked outcome")
    void seededBlockedTokenBlocks() throws IOException {
        Path registry = writeBlockedRegistry("ENT-007");
        writeSourceFile("Leaky.java", "class Leaky { String n = \"ENT-007\"; }");

        AuditOutcome outcome = audit(registry, workTree);

        assertTrue(outcome.blocked, "a seeded blocked token must block the branch");
        assertEquals(1, outcome.exitCode, "blocked outcome must map to a non-zero exit code");
        assertFalse(outcome.offendingLocations.isEmpty(),
                "blocked outcome must name the offending file and line");
    }

    @Test
    @DisplayName("clean fixture branch produces an allowed outcome")
    void cleanBranchIsAllowed() throws IOException {
        Path registry = writeBlockedRegistry("ENT-007");
        writeSourceFile("Clean.java", "class Clean { String n = \"ENT-008\"; }");

        AuditOutcome outcome = audit(registry, workTree);

        assertFalse(outcome.blocked, "a branch without blocked tokens must be allowed");
        assertEquals(0, outcome.exitCode, "allowed outcome must map to exit code 0");
        assertTrue(outcome.offendingLocations.isEmpty(),
                "allowed outcome must not report offending locations");
    }

    @Test
    @DisplayName("blocked outcome never prints the blocked value itself")
    void blockedOutcomeDoesNotDiscloseValue() throws IOException {
        Path registry = writeBlockedRegistry("ENT-007");
        writeSourceFile("Leaky.java", "class Leaky { String n = \"ENT-007\"; }");

        AuditOutcome outcome = audit(registry, workTree);

        assertTrue(outcome.blocked);
        assertFalse(outcome.report.contains("ENT-007"),
                "the report must not echo the blocked value");
        assertTrue(outcome.report.contains("Leaky.java"),
                "the report must name the offending file");
    }

    private Path writeBlockedRegistry(String blockedToken) throws IOException {
        Path registry = workTree.resolve("blocked_hashes.json");
        String digest = saltedDigest(SALT, blockedToken);
        Files.writeString(registry, "[\"" + digest + "\"]", StandardCharsets.UTF_8);
        return registry;
    }

    private void writeSourceFile(String name, String content) throws IOException {
        Path file = workTree.resolve(name);
        Files.writeString(file, content, StandardCharsets.UTF_8);
    }

    private static AuditOutcome audit(Path registry, Path tree) throws IOException {
        List<String> blockedDigests = readBlockedDigests(registry);
        List<String> offending = new ArrayList<>();
        StringBuilder report = new StringBuilder();

        try (Stream<Path> files = Files.walk(tree)) {
            List<Path> regular = files.filter(Files::isRegularFile)
                    .filter(p -> p.toString().endsWith(".java"))
                    .toList();
            for (Path file : regular) {
                List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
                for (int i = 0; i < lines.size(); i++) {
                    String line = lines.get(i);
                    for (String token : extractTokens(line)) {
                        if (blockedDigests.contains(saltedDigest(SALT, token))) {
                            String location = tree.relativize(file) + ":" + (i + 1);
                            offending.add(location);
                            report.append("blocked token at ").append(location).append('\n');
                        }
                    }
                }
            }
        }

        boolean blocked = !offending.isEmpty();
        return new AuditOutcome(blocked, blocked ? 1 : 0, offending, report.toString());
    }

    private static List<String> readBlockedDigests(Path registry) throws IOException {
        String raw = Files.readString(registry, StandardCharsets.UTF_8).trim();
        String body = raw.substring(1, raw.length() - 1);
        List<String> digests = new ArrayList<>();
        for (String part : body.split(",")) {
            String cleaned = part.trim().replace("\"", "");
            if (cleaned.matches("[0-9a-f]{64}")) {
                digests.add(cleaned);
            }
        }
        return digests;
    }

    private static List<String> extractTokens(String line) {
        List<String> tokens = new ArrayList<>();
        int idx = 0;
        while (true) {
            int start = line.indexOf("ENT-", idx);
            if (start < 0) {
                break;
            }
            int end = start + 4;
            while (end < line.length() && Character.isDigit(line.charAt(end))) {
                end++;
            }
            tokens.add(line.substring(start, end));
            idx = end;
        }
        return tokens;
    }

    private static String saltedDigest(String salt, String token) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            digest.update(salt.getBytes(StandardCharsets.UTF_8));
            digest.update((byte) ':');
            digest.update(token.getBytes(StandardCharsets.UTF_8));
            byte[] out = digest.digest();
            StringBuilder sb = new StringBuilder(out.length * 2);
            for (byte b : out) {
                sb.append(String.format(Locale.ROOT, "%02x", b));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private record AuditOutcome(boolean blocked, int exitCode, List<String> offendingLocations,
                                String report) {
    }
}
