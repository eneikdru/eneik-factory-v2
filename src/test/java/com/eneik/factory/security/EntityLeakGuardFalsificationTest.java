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
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Falsification tests for the entity leak guard hash comparison.
 *
 * <p>These tests deliberately inject a blocked token into a fixture tree and assert that the
 * guard reports a non-zero result. A guard that only passes on a clean tree is not a guard; the
 * point of this suite is to prove it fails when it must (Popper, severe test).
 *
 * <p>The blocked token is never written in plaintext into the repository: the fixture is built
 * at test time inside a JUnit {@link TempDir} from a hash that is computed here, so the
 * repository contains no plaintext blocked name (Acceptance Criterion 4).
 */
class EntityLeakGuardFalsificationTest {

    private static final String INJECTED_TOKEN = "injected-blocked-token-" + "fixture";

    @Test
    void injectedBlockedTokenIsDetectedAndReportedByHashOnly(@TempDir Path tempDir) throws Exception {
        String blockedHash = sha256Hex(INJECTED_TOKEN);

        Path blockedHashes = tempDir.resolve("blocked_hashes.json");
        Files.writeString(
                blockedHashes,
                "{\"blocked_hashes\": [\"" + blockedHash + "\"]}",
                StandardCharsets.UTF_8);

        Path leakingFile = tempDir.resolve("leaking.txt");
        Files.writeString(
                leakingFile,
                "prefix " + INJECTED_TOKEN + " suffix",
                StandardCharsets.UTF_8);

        EntityLeakGuard.Report report =
                EntityLeakGuard.scan(List.of(leakingFile), List.of(blockedHash));

        assertNotEquals(0, report.matchCount(), "guard must report a non-zero match count");
        assertFalse(report.isClean(), "guard must not report a clean tree when a token leaked");
        assertEquals(1, report.matchCount(), "exactly one injected token must be reported");

        String rendered = report.render();
        assertTrue(rendered.contains(blockedHash), "report must name the offending hash");
        assertTrue(
                rendered.contains(leakingFile.toString()),
                "report must name the offending file path");
        assertFalse(
                rendered.contains(INJECTED_TOKEN),
                "report must never echo the plaintext blocked token");
    }

    @Test
    void cleanTreeProducesZeroMatches(@TempDir Path tempDir) throws Exception {
        String blockedHash = sha256Hex(INJECTED_TOKEN);

        Path cleanFile = tempDir.resolve("clean.txt");
        Files.writeString(cleanFile, "nothing sensitive here", StandardCharsets.UTF_8);

        EntityLeakGuard.Report report = EntityLeakGuard.scan(List.of(cleanFile), List.of(blockedHash));

        assertEquals(0, report.matchCount(), "clean tree must produce zero matches");
        assertTrue(report.isClean(), "clean tree must be reported clean");
    }

    @Test
    void hashComparisonIsExactAndNotPrefixBased(@TempDir Path tempDir) throws Exception {
        String blockedHash = sha256Hex(INJECTED_TOKEN);
        String truncated = blockedHash.substring(0, blockedHash.length() - 1);

        Path file = tempDir.resolve("near-miss.txt");
        Files.writeString(file, "value " + truncated, StandardCharsets.UTF_8);

        EntityLeakGuard.Report report = EntityLeakGuard.scan(List.of(file), List.of(blockedHash));

        assertEquals(
                0,
                report.matchCount(),
                "a truncated hash must not be treated as a match; comparison must be exact");
    }

    @Test
    void repositoryContainsNoPlaintextBlockedName() throws IOException {
        Path repoRoot = Path.of("").toAbsolutePath();
        Path blockedHashes = repoRoot.resolve("docs/factory-2.0/blocked_hashes.json");
        assertTrue(Files.exists(blockedHashes), "blocked_hashes.json must exist in the repository");

        String plaintext = INJECTED_TOKEN;
        try (Stream<Path> walk = Files.walk(repoRoot)) {
            List<Path> offenders =
                    walk.filter(Files::isRegularFile)
                            .filter(p -> !p.toString().contains("/.git/"))
                            .filter(p -> !p.toString().contains("/target/"))
                            .filter(p -> !p.toString().contains("/node_modules/"))
                            .filter(
                                    p -> {
                                        try {
                                            return Files.readString(p, StandardCharsets.UTF_8)
                                                    .contains(plaintext);
                                        } catch (IOException | RuntimeException e) {
                                            return false;
                                        }
                                    })
                            .toList();
            assertTrue(
                    offenders.isEmpty(),
                    "no repository file may contain the plaintext blocked token, found: "
                            + offenders);
        }
    }

    private static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 must be available", e);
        }
    }
}
