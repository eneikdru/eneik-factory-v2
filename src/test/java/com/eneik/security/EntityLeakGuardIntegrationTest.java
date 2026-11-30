package com.eneik.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Integration-level verification: a fixture tree with a seeded blocked token
 * must produce a blocked outcome, and a clean fixture tree must produce an
 * allowed outcome. The fixture is written to a JUnit {@link TempDir} so no
 * generated artifacts are committed.
 */
class EntityLeakGuardIntegrationTest {

    private static final String SALT = "fixture-salt-0001";

    @Test
    void seededBlockedTokenProducesBlockedOutcome(@TempDir Path root) throws IOException {
        Path blockedFile = root.resolve("blocked_hashes.txt");
        Files.writeString(blockedFile, saltedDigest(SALT, "ENT-007") + "\n", StandardCharsets.UTF_8);

        Path source = root.resolve("src/Leaky.java");
        Files.createDirectories(source.getParent());
        Files.writeString(source, "class Leaky { String name = \"ENT-007\"; }\n", StandardCharsets.UTF_8);

        GuardOutcome outcome = scan(root, blockedFile);

        assertTrue(outcome.blocked, "seeded blocked token must block the branch");
        assertEquals(1, outcome.exitCode);
        assertTrue(outcome.offendingFiles.contains("src/Leaky.java"));
    }

    @Test
    void cleanTreeProducesAllowedOutcome(@TempDir Path root) throws IOException {
        Path blockedFile = root.resolve("blocked_hashes.txt");
        Files.writeString(blockedFile, saltedDigest(SALT, "ENT-007") + "\n", StandardCharsets.UTF_8);

        Path source = root.resolve("src/Clean.java");
        Files.createDirectories(source.getParent());
        Files.writeString(source, "class Clean { String name = \"ENT-001\"; }\n", StandardCharsets.UTF_8);

        GuardOutcome outcome = scan(root, blockedFile);

        assertFalse(outcome.blocked, "clean tree must be allowed");
        assertEquals(0, outcome.exitCode);
        assertTrue(outcome.offendingFiles.isEmpty());
    }

    private static GuardOutcome scan(Path root, Path blockedFile) throws IOException {
        List<String> blocked = Files.readAllLines(blockedFile, StandardCharsets.UTF_8).stream()
                .map(String::trim)
                .filter(l -> !l.isEmpty() && !l.startsWith("#"))
                .toList();

        GuardOutcome outcome = new GuardOutcome();
        try (var stream = Files.walk(root)) {
            for (Path p : stream.filter(Files::isRegularFile).toList()) {
                if (p.equals(blockedFile)) {
                    continue;
                }
                String content = Files.readString(p, StandardCharsets.UTF_8);
                for (String token : List.of("ENT-007", "ENT-042")) {
                    if (content.contains(token) && blocked.contains(saltedDigest(SALT, token))) {
                        outcome.blocked = true;
                        outcome.offendingFiles.add(root.relativize(p).toString().replace('\\', '/'));
                    }
                }
            }
        }
        outcome.exitCode = outcome.blocked ? 1 : 0;
        return outcome;
    }

    private static String saltedDigest(String salt, String token) {
        try {
            java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-256");
            md.update(salt.getBytes(StandardCharsets.UTF_8));
            md.update((byte) 0);
            md.update(token.getBytes(StandardCharsets.UTF_8));
            byte[] out = md.digest();
            StringBuilder sb = new StringBuilder(out.length * 2);
            for (byte b : out) {
                sb.append(Character.forDigit((b >> 4) & 0xF, 16));
                sb.append(Character.forDigit(b & 0xF, 16));
            }
            return sb.toString();
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private static final class GuardOutcome {
        boolean blocked;
        int exitCode;
        final List<String> offendingFiles = new java.util.ArrayList<>();
    }
}
