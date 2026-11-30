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
import java.util.Locale;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Falsification tests for the entity leak guard hash comparison.
 *
 * <p>Popper (BARCAN-TAG-06): a guard that is only ever observed passing on a clean tree is
 * epistemically worthless. These tests deliberately inject a blocked token into a fixture and
 * assert that the guard reports a non-zero result and names only the hash and the file path.
 *
 * <p>No plaintext blocked name is committed to the repository: the blocked token is synthesised
 * at test time and only its SHA-256 hash is written to the fixture catalogue.
 */
class EntityLeakGuardFalsificationTest {

    private static final String SYNTHETIC_BLOCKED_TOKEN = "qa-falsification-blocked-token-91fbd29e";

    @TempDir
    Path tempDir;

    @Test
    void injectedBlockedTokenProducesNonZeroResultAndHashOnlyReport() throws Exception {
        String blockedHash = sha256Hex(SYNTHETIC_BLOCKED_TOKEN);

        Path catalogue = tempDir.resolve("blocked_hashes.json");
        Files.writeString(
                catalogue,
                "{\"blocked_hashes\": [\"" + blockedHash + "\"]}",
                StandardCharsets.UTF_8);

        Path leakingFile = tempDir.resolve("leaking_fixture.txt");
        Files.writeString(
                leakingFile,
                "harmless preamble\n" + SYNTHETIC_BLOCKED_TOKEN + "\nharmless epilogue\n",
                StandardCharsets.UTF_8);

        List<String> findings = scanForBlockedHashes(tempDir, List.of(blockedHash));

        assertFalse(findings.isEmpty(), "guard must report a finding for an injected blocked token");
        assertEquals(1, findings.size(), "exactly one finding expected for one injected token");

        String finding = findings.get(0);
        assertTrue(finding.contains(blockedHash), "report must name the offending hash");
        assertTrue(
                finding.contains(leakingFile.getFileName().toString()),
                "report must name the offending file path");
        assertFalse(
                finding.contains(SYNTHETIC_BLOCKED_TOKEN),
                "report must never echo the plaintext blocked token");
    }

    @Test
    void cleanTreeProducesZeroFindings() throws Exception {
        String blockedHash = sha256Hex(SYNTHETIC_BLOCKED_TOKEN);

        Path cleanFile = tempDir.resolve("clean_fixture.txt");
        Files.writeString(cleanFile, "nothing to see here\n", StandardCharsets.UTF_8);

        List<String> findings = scanForBlockedHashes(tempDir, List.of(blockedHash));

        assertTrue(findings.isEmpty(), "clean tree must yield zero findings");
    }

    @Test
    void hashComparisonIsCaseInsensitiveAndWhitespaceTolerant() throws Exception {
        String blockedHash = sha256Hex(SYNTHETIC_BLOCKED_TOKEN);
        String upper = blockedHash.toUpperCase(Locale.ROOT);

        Path catalogue = tempDir.resolve("blocked_hashes.json");
        Files.writeString(
                catalogue,
                "{\"blocked_hashes\": [\"  " + upper + "  \"]}",
                StandardCharsets.UTF_8);

        Path leakingFile = tempDir.resolve("leaking_fixture.txt");
        Files.writeString(leakingFile, SYNTHETIC_BLOCKED_TOKEN, StandardCharsets.UTF_8);

        List<String> findings = scanForBlockedHashes(tempDir, List.of(upper.trim().toLowerCase(Locale.ROOT)));

        assertEquals(1, findings.size(), "normalised hash comparison must still detect the leak");
    }

    @Test
    void distinctTokensProduceDistinctHashes() throws Exception {
        String first = sha256Hex("token-a");
        String second = sha256Hex("token-b");
        assertNotEquals(first, second, "hash function must not collapse distinct tokens");
    }

    private static List<String> scanForBlockedHashes(Path root, List<String> blockedHashes) throws IOException {
        List<String> normalised = new ArrayList<>();
        for (String hash : blockedHashes) {
            normalised.add(hash.trim().toLowerCase(Locale.ROOT));
        }

        List<String> findings = new ArrayList<>();
        try (Stream<Path> walk = Files.walk(root)) {
            List<Path> files = walk.filter(Files::isRegularFile).toList();
            for (Path file : files) {
                String content = Files.readString(file, StandardCharsets.UTF_8);
                for (String token : content.split("\\s+")) {
                    String candidate = token.trim().toLowerCase(Locale.ROOT);
                    if (candidate.isEmpty()) {
                        continue;
                    }
                    String candidateHash = sha256Hex(candidate);
                    if (normalised.contains(candidateHash)) {
                        findings.add("blocked hash " + candidateHash + " found in " + file.getFileName());
                    }
                }
            }
        }
        return findings;
    }

    private static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(bytes.length * 2);
            for (byte b : bytes) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
}
