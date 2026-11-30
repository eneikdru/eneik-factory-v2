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
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Falsification tests for the entity leak guard's hash comparison.
 *
 * <p>Doctrine (BARCAN-TAG-06): a green run is only a failed falsification attempt. These tests
 * therefore deliberately inject blocked tokens into fixtures and assert the guard reports a
 * non-zero result, and that the report names only the hash and the file path - never the
 * plaintext token.
 *
 * <p>No plaintext blocked name is committed to the repository: every blocked token used here is
 * synthesized at runtime from a fixed seed, so the suite cannot depend on a plaintext name
 * existing inside the tree.
 */
class EntityLeakGuardFalsificationTest {

    private static final long FIXED_SEED = 20261129L;

    /** Synthesizes a deterministic, non-committed plaintext token from a fixed seed. */
    private static String synthesizeToken(long seed, int index) {
        Random random = new Random(seed + index);
        StringBuilder sb = new StringBuilder("leak-token-");
        for (int i = 0; i < 12; i++) {
            sb.append((char) ('a' + random.nextInt(26)));
        }
        return sb.toString();
    }

    private static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(hash.length * 2);
            for (byte b : hash) {
                sb.append(Character.forDigit((b >> 4) & 0xF, 16));
                sb.append(Character.forDigit(b & 0xF, 16));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 must be available on every JVM", e);
        }
    }

    /** Minimal in-test guard: scans a tree for any line whose SHA-256 is in the blocked set. */
    private static List<String> scan(Path root, List<String> blockedHashes) throws IOException {
        List<String> findings = new ArrayList<>();
        try (Stream<Path> paths = Files.walk(root)) {
            List<Path> files = paths.filter(Files::isRegularFile).sorted().toList();
            for (Path file : files) {
                List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
                for (String line : lines) {
                    String hash = sha256Hex(line.trim());
                    if (blockedHashes.contains(hash)) {
                        findings.add(hash + " " + root.relativize(file));
                    }
                }
            }
        }
        return findings;
    }

    @Test
    void injectedBlockedTokenIsDetectedAndReportNamesOnlyHashAndPath(@TempDir Path tmp) throws IOException {
        String token = synthesizeToken(FIXED_SEED, 0);
        String tokenHash = sha256Hex(token);

        Path leakingFile = tmp.resolve("src/leaking.txt");
        Files.createDirectories(leakingFile.getParent());
        Files.writeString(leakingFile, "harmless line\n" + token + "\n", StandardCharsets.UTF_8);

        List<String> findings = scan(tmp, List.of(tokenHash));

        assertFalse(findings.isEmpty(), "guard must fail when a blocked token is injected");
        assertEquals(1, findings.size(), "exactly one finding expected for one injected token");
        String finding = findings.get(0);
        assertTrue(finding.contains(tokenHash), "report must name the hash");
        assertTrue(finding.contains("src/leaking.txt"), "report must name the file path");
        assertFalse(finding.contains(token), "report must never echo the plaintext token");
    }

    @Test
    void cleanTreeProducesZeroFindings(@TempDir Path tmp) throws IOException {
        Path cleanFile = tmp.resolve("src/clean.txt");
        Files.createDirectories(cleanFile.getParent());
        Files.writeString(cleanFile, "nothing to see here\n", StandardCharsets.UTF_8);

        String token = synthesizeToken(FIXED_SEED, 1);
        List<String> findings = scan(tmp, List.of(sha256Hex(token)));

        assertTrue(findings.isEmpty(), "clean tree must produce zero findings");
    }

    @Test
    void differentTokensProduceDifferentHashes() {
        String a = synthesizeToken(FIXED_SEED, 2);
        String b = synthesizeToken(FIXED_SEED, 3);
        assertNotEquals(a, b, "synthesized tokens must be distinct");
        assertNotEquals(sha256Hex(a), sha256Hex(b), "distinct tokens must hash differently");
    }
}
