package com.eneik.factory.registry;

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
import java.util.HexFormat;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Falsification tests for the entity leak guard.
 *
 * <p>These tests deliberately inject a blocked token into a fixture tree and assert that the
 * guard refuses the tree (non-zero result) and that the emitted report names only the hash and
 * the file path - never the plaintext token. A guard that only passes on a clean tree is not a
 * guard; it must be proven to fail when it must.
 */
class EntityLeakGuardFalsificationTest {

    private static final String INJECTED_TOKEN = "injected-blocked-token-fixture";

    @Test
    void injectedBlockedTokenIsDetectedAndReportNamesOnlyHashAndPath(@TempDir Path tree)
            throws IOException {
        Path leaking = tree.resolve("src/main/java/com/example/Leaking.java");
        Files.createDirectories(leaking.getParent());
        Files.writeString(
                leaking,
                "package com.example;\n\nclass Leaking {\n    String s = \""
                        + INJECTED_TOKEN
                        + "\";\n}\n",
                StandardCharsets.UTF_8);

        String hash = sha256Hex(INJECTED_TOKEN);
        EntityLeakGuard guard = EntityLeakGuard.withBlockedHashes(List.of(hash));

        EntityLeakGuard.Result result = guard.scan(tree);

        assertNotEquals(0, result.exitCode(), "guard must return non-zero on an injected leak");
        assertFalse(result.matches().isEmpty(), "guard must report at least one match");
        EntityLeakGuard.Match match = result.matches().get(0);
        assertEquals(hash, match.hash(), "report must name the blocked hash");
        assertTrue(
                match.filePath().endsWith("Leaking.java"),
                "report must name the offending file path");
        assertFalse(
                result.report().contains(INJECTED_TOKEN),
                "report must never echo the plaintext blocked token");
    }

    @Test
    void cleanTreePassesWithZeroMatches(@TempDir Path tree) throws IOException {
        Path clean = tree.resolve("src/main/java/com/example/Clean.java");
        Files.createDirectories(clean.getParent());
        Files.writeString(
                clean,
                "package com.example;\n\nclass Clean {\n    int x = 1;\n}\n",
                StandardCharsets.UTF_8);

        EntityLeakGuard guard = EntityLeakGuard.withBlockedHashes(List.of(sha256Hex(INJECTED_TOKEN)));

        EntityLeakGuard.Result result = guard.scan(tree);

        assertEquals(0, result.exitCode(), "clean tree must pass");
        assertTrue(result.matches().isEmpty(), "clean tree must report zero matches");
    }

    @Test
    void guardDoesNotDependOnPlaintextBlockedNameInRepository() throws IOException {
        Path repoRoot = Path.of("").toAbsolutePath();
        try (Stream<Path> files = Files.walk(repoRoot)) {
            boolean plaintextPresent =
                    files.filter(Files::isRegularFile)
                            .filter(p -> !p.toString().contains("target"))
                            .filter(p -> !p.toString().contains(".git"))
                            .anyMatch(this::fileContainsInjectedToken);
            assertFalse(
                    plaintextPresent,
                    "no committed file may contain the plaintext blocked token");
        }
    }

    private boolean fileContainsInjectedToken(Path path) {
        try {
            String content = Files.readString(path, StandardCharsets.UTF_8);
            return content.contains(INJECTED_TOKEN);
        } catch (IOException | RuntimeException e) {
            return false;
        }
    }

    private static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
}
