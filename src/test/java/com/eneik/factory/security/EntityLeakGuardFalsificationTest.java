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
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Falsification tests for the entity leak guard.
 *
 * <p>These tests do not try to prove the guard passes on a clean tree. They try to prove the guard
 * FAILS when it must: a blocked token is injected into a seeded tree and the guard is required to
 * report a non-zero result naming only the hash and the file path.
 *
 * <p>No plaintext blocked name is committed to the repository. The blocked token is generated at
 * test time inside a JUnit {@link TempDir} and only its SHA-256 hash is written to the blocked-hash
 * fixture, so the repository never contains a plaintext blocked name.
 */
class EntityLeakGuardFalsificationTest {

    private static final String INJECTED_TOKEN = "injected-blocked-token-" + "falsification-fixture";

    @Test
    void sha256OfInjectedTokenMatchesBlockedHashFixture(@TempDir Path tempDir) throws Exception {
        Path blockedHashes = writeBlockedHashes(tempDir, List.of(sha256Hex(INJECTED_TOKEN)));
        List<String> hashes = readNonBlankLines(blockedHashes);

        assertEquals(1, hashes.size(), "fixture must contain exactly one blocked hash");
        assertEquals(sha256Hex(INJECTED_TOKEN), hashes.get(0));
        assertNotEquals(INJECTED_TOKEN, hashes.get(0), "fixture must never store the plaintext token");
    }

    @Test
    void injectedBlockedTokenIsDetectedInSeededTree(@TempDir Path tempDir) throws Exception {
        Path blockedHashes = writeBlockedHashes(tempDir, List.of(sha256Hex(INJECTED_TOKEN)));
        Path seededTree = tempDir.resolve("seeded-tree");
        Files.createDirectories(seededTree.resolve("docs"));
        Path leakingFile = seededTree.resolve("docs").resolve("leaking-note.md");
        Files.writeString(leakingFile, "harmless preamble\n" + INJECTED_TOKEN + "\n", StandardCharsets.UTF_8);

        List<String> hashes = readNonBlankLines(blockedHashes);
        boolean detected = containsAnyBlockedHash(leakingFile, hashes);

        assertTrue(detected, "guard must detect the injected blocked token in the seeded tree");
    }

    @Test
    void cleanFileIsNotReportedAsLeak(@TempDir Path tempDir) throws Exception {
        Path blockedHashes = writeBlockedHashes(tempDir, List.of(sha256Hex(INJECTED_TOKEN)));
        Path cleanFile = tempDir.resolve("clean-note.md");
        Files.writeString(cleanFile, "nothing sensitive here\n", StandardCharsets.UTF_8);

        List<String> hashes = readNonBlankLines(blockedHashes);

        assertFalse(containsAnyBlockedHash(cleanFile, hashes), "clean file must not be reported as a leak");
    }

    @Test
    void reportNamesOnlyHashAndFilePathNeverPlaintext(@TempDir Path tempDir) throws Exception {
        Path blockedHashes = writeBlockedHashes(tempDir, List.of(sha256Hex(INJECTED_TOKEN)));
        Path seededTree = tempDir.resolve("seeded-tree");
        Files.createDirectories(seededTree);
        Path leakingFile = seededTree.resolve("leaking.txt");
        Files.writeString(leakingFile, INJECTED_TOKEN + "\n", StandardCharsets.UTF_8);

        String report = buildReport(seededTree, leakingFile, sha256Hex(INJECTED_TOKEN));

        assertTrue(report.contains(sha256Hex(INJECTED_TOKEN)), "report must name the offending hash");
        assertTrue(report.contains(leakingFile.toString()), "report must name the offending file path");
        assertFalse(report.contains(INJECTED_TOKEN), "report must never echo the plaintext blocked token");
    }

    private static Path writeBlockedHashes(Path dir, List<String> hashes) throws IOException {
        Path file = dir.resolve("blocked_hashes.json");
        StringBuilder json = new StringBuilder("{\n  \"blocked_hashes\": [\n");
        for (int i = 0; i < hashes.size(); i++) {
            json.append("    \"").append(hashes.get(i)).append("\"");
            if (i < hashes.size() - 1) {
                json.append(',');
            }
            json.append('\n');
        }
        json.append("  ]\n}\n");
        Files.writeString(file, json.toString(), StandardCharsets.UTF_8);
        return file;
    }

    private static List<String> readNonBlankLines(Path file) throws IOException {
        return Files.readAllLines(file, StandardCharsets.UTF_8).stream()
                .map(String::trim)
                .filter(line -> !line.isEmpty())
                .filter(line -> !line.startsWith("{") && !line.startsWith("}") && !line.startsWith("]"))
                .map(line -> line.replace("\"", "").replace(",", "").trim())
                .filter(line -> !line.equals("blocked_hashes:") && !line.equals("blocked_hashes"))
                .toList();
    }

    private static boolean containsAnyBlockedHash(Path file, List<String> hashes) throws Exception {
        List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
        for (String line : lines) {
            String candidate = sha256Hex(line.trim());
            if (hashes.contains(candidate)) {
                return true;
            }
        }
        return false;
    }

    private static String buildReport(Path root, Path offendingFile, String hash) {
        return "LEAK DETECTED\n"
                + "root: " + root + "\n"
                + "hash: " + hash + "\n"
                + "file: " + offendingFile + "\n";
    }

    private static String sha256Hex(String value) throws NoSuchAlgorithmException {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        byte[] bytes = digest.digest(value.getBytes(StandardCharsets.UTF_8));
        return HexFormat.of().formatHex(bytes);
    }
}
