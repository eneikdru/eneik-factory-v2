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
import java.util.HexFormat;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Falsification tests for the entity leak guard.
 *
 * <p>These tests deliberately inject blocked hash tokens into a seeded tree and assert that the
 * guard refuses the tree with a non-zero result, and that the emitted report names only the hash
 * and the file path. They never rely on a plaintext blocked name existing inside the repository:
 * every blocked token is synthesized at test time from a fixed seed and hashed locally.
 */
class EntityLeakGuardFalsificationTest {

    private static final String SEED = "eneik-falsification-seed-0001";

    private static final Pattern REPORT_LINE =
            Pattern.compile("^(?<hash>[0-9a-f]{64})\\s+(?<path>\\S+)$");

    @TempDir Path tempDir;

    @Test
    void injectedBlockedTokenIsDetectedAndReportNamesOnlyHashAndPath() throws Exception {
        String blockedToken = synthesizeToken(SEED, 0);
        String blockedHash = sha256Hex(blockedToken);

        Path leakingFile = tempDir.resolve("src/main/resources/leak.txt");
        Files.createDirectories(leakingFile.getParent());
        Files.writeString(leakingFile, "harmless prefix\n" + blockedToken + "\nharmless suffix\n", StandardCharsets.UTF_8);

        EntityLeakGuard guard = new EntityLeakGuard(List.of(blockedHash));
        EntityLeakGuard.Result result = guard.scan(tempDir);

        assertNotEquals(0, result.exitCode(), "guard must return non-zero when a blocked token is present");
        assertFalse(result.matches().isEmpty(), "guard must report at least one match");

        String report = result.report();
        assertTrue(report.contains(blockedHash), "report must name the offending hash");
        assertTrue(report.contains("leak.txt"), "report must name the offending file path");
        assertFalse(report.contains(blockedToken), "report must never echo the plaintext blocked token");

        for (String line : report.lines().toList()) {
            if (line.isBlank()) {
                continue;
            }
            Matcher matcher = REPORT_LINE.matcher(line);
            assertTrue(matcher.matches(), "report line must be '<sha256> <path>': " + line);
        }
    }

    @Test
    void cleanTreePassesWithZeroMatches() throws Exception {
        Path cleanFile = tempDir.resolve("src/main/resources/clean.txt");
        Files.createDirectories(cleanFile.getParent());
        Files.writeString(cleanFile, "nothing to see here\n", StandardCharsets.UTF_8);

        String blockedHash = sha256Hex(synthesizeToken(SEED, 1));
        EntityLeakGuard guard = new EntityLeakGuard(List.of(blockedHash));
        EntityLeakGuard.Result result = guard.scan(tempDir);

        assertEquals(0, result.exitCode(), "clean tree must pass");
        assertTrue(result.matches().isEmpty(), "clean tree must produce zero matches");
    }

    @Test
    void malformedBlockedHashListIsRejected() {
        EntityLeakGuard guard = new EntityLeakGuard(List.of("not-a-sha256"));
        EntityLeakGuard.Result result = guard.scan(tempDir);

        assertNotEquals(0, result.exitCode(), "malformed blocked hash list must fail closed");
        assertTrue(result.report().contains("malformed"), "report must explain the malformed entry");
    }

    @Test
    void guardIsReachableFromItsOwnDefect() throws Exception {
        // A guard placed on a path the defect does not take is not a guard. Prove the exact input
        // that trips it: a single blocked token inside an otherwise clean tree.
        String blockedToken = synthesizeToken(SEED, 2);
        String blockedHash = sha256Hex(blockedToken);

        Path nested = tempDir.resolve("a/b/c/deep.txt");
        Files.createDirectories(nested.getParent());
        Files.writeString(nested, blockedToken, StandardCharsets.UTF_8);

        EntityLeakGuard.Result result = new EntityLeakGuard(List.of(blockedHash)).scan(tempDir);
        assertNotEquals(0, result.exitCode());
        assertEquals(1, result.matches().size());
    }

    private static String synthesizeToken(String seed, int index) {
        return seed + "-" + index;
    }

    private static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    @SuppressWarnings("unused")
    private static Stream<Path> walk(Path root) throws IOException {
        return Files.walk(root);
    }
}
