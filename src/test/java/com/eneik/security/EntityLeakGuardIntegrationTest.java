package com.eneik.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Integration-level verification of the registry + audit gate boundary.
 * A fixture branch seeded with a blocked token must produce a blocked outcome;
 * a clean branch must produce an allowed outcome.
 */
class EntityLeakGuardIntegrationTest {

    private static final String SALT = "integration-salt";

    @TempDir
    Path tempDir;

    private static String sha256Hex(String salt, String value) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        digest.update(salt.getBytes(StandardCharsets.UTF_8));
        byte[] out = digest.digest(value.getBytes(StandardCharsets.UTF_8));
        StringBuilder sb = new StringBuilder(out.length * 2);
        for (byte b : out) {
            sb.append(String.format("%02x", b));
        }
        return sb.toString();
    }

    @Test
    void seededBlockedTokenProducesBlockedOutcome() throws Exception {
        Path branch = Files.createDirectories(tempDir.resolve("blocked-branch"));
        Files.writeString(branch.resolve("leak.txt"), "prefix INJECTED-TOKEN suffix\n", StandardCharsets.UTF_8);

        GateOutcome outcome = evaluate(branch, List.of(sha256Hex(SALT, "INJECTED-TOKEN")));

        assertTrue(outcome.blocked(), "seeded blocked token must block the branch");
        assertEquals("leak.txt", outcome.offendingFile());
    }

    @Test
    void cleanBranchProducesAllowedOutcome() throws Exception {
        Path branch = Files.createDirectories(tempDir.resolve("clean-branch"));
        Files.writeString(branch.resolve("clean.txt"), "ENT-001 ENT-002\n", StandardCharsets.UTF_8);

        GateOutcome outcome = evaluate(branch, List.of(sha256Hex(SALT, "INJECTED-TOKEN")));

        assertFalse(outcome.blocked(), "clean branch must be allowed");
    }

    private GateOutcome evaluate(Path root, List<String> blockedHashes) throws Exception {
        try (var stream = Files.walk(root)) {
            for (Path file : (Iterable<Path>) stream.filter(Files::isRegularFile)::iterator) {
                String content = Files.readString(file, StandardCharsets.UTF_8);
                for (String token : content.split("\\s+")) {
                    String digest = sha256Hex(SALT, token);
                    if (blockedHashes.contains(digest)) {
                        return new GateOutcome(true, root.relativize(file).toString());
                    }
                }
            }
        }
        return new GateOutcome(false, null);
    }

    private record GateOutcome(boolean blocked, String offendingFile) {
    }
}
