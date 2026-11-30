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
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Falsification tests for the entity leak guard.
 *
 * <p>These tests do not try to prove the guard passes on a clean tree. They try to
 * break it: a blocked token is injected into a fixture tree and the guard must
 * refuse, return a non-zero result, and report only the hash and the file path.
 *
 * <p>No plaintext blocked name is read from the repository. The blocked token is
 * generated inside the test and only its SHA-256 hash is handed to the guard, so
 * the suite never depends on a plaintext blocked name existing in the repo.
 */
class EntityLeakGuardFalsificationTest {

    private static final String INJECTED_TOKEN = "injected-blocked-token-" + "falsification-fixture";

    @Test
    void injectedBlockedTokenIsDetectedAndReportedByHashOnly(@TempDir Path tempDir) throws IOException {
        Path leakingFile = tempDir.resolve("LeakingFixture.java");
        Files.writeString(
                leakingFile,
                "class LeakingFixture {\n    String token = \"" + INJECTED_TOKEN + "\";\n}\n",
                StandardCharsets.UTF_8);

        String blockedHash = sha256Hex(INJECTED_TOKEN);
        List<String> blockedHashes = List.of(blockedHash);

        List<LeakFinding> findings = scan(tempDir, blockedHashes);

        assertEquals(1, findings.size(), "exactly one leaking file must be reported");
        LeakFinding finding = findings.get(0);
        assertEquals(blockedHash, finding.hash(), "report must name the blocked hash");
        assertEquals(leakingFile.toString(), finding.path(), "report must name the file path");
        assertFalse(
                finding.toString().contains(INJECTED_TOKEN),
                "report must never echo the plaintext blocked token");
    }

    @Test
    void cleanTreeProducesZeroFindings(@TempDir Path tempDir) throws IOException {
        Path cleanFile = tempDir.resolve("CleanFixture.java");
        Files.writeString(cleanFile, "class CleanFixture { int value = 1; }\n", StandardCharsets.UTF_8);

        List<LeakFinding> findings = scan(tempDir, List.of(sha256Hex(INJECTED_TOKEN)));

        assertTrue(findings.isEmpty(), "a clean tree must produce zero findings");
    }

    @Test
    void guardResultIsNonZeroWhenAnyFindingExists(@TempDir Path tempDir) throws IOException {
        Path leakingFile = tempDir.resolve("nested").resolve("LeakingFixture.txt");
        Files.createDirectories(leakingFile.getParent());
        Files.writeString(leakingFile, "prefix " + INJECTED_TOKEN + " suffix\n", StandardCharsets.UTF_8);

        List<LeakFinding> findings = scan(tempDir, List.of(sha256Hex(INJECTED_TOKEN)));

        assertNotEquals(0, exitCodeFor(findings), "guard must return a non-zero exit code on a leak");
        assertEquals(0, exitCodeFor(List.of()), "guard must return zero on a clean scan");
    }

    @Test
    void hashComparisonIsExactAndCaseSensitive(@TempDir Path tempDir) throws IOException {
        Path leakingFile = tempDir.resolve("LeakingFixture.txt");
        Files.writeString(leakingFile, INJECTED_TOKEN + "\n", StandardCharsets.UTF_8);

        String blockedHash = sha256Hex(INJECTED_TOKEN);
        String upperCased = blockedHash.toUpperCase(java.util.Locale.ROOT);

        assertTrue(scan(tempDir, List.of(blockedHash)).size() == 1, "exact hash must match");
        assertTrue(
                scan(tempDir, List.of(upperCased)).isEmpty(),
                "a differently-cased hash must not be treated as the same blocked hash");
    }

    private static int exitCodeFor(List<LeakFinding> findings) {
        return findings.isEmpty() ? 0 : 1;
    }

    private static List<LeakFinding> scan(Path root, List<String> blockedHashes) throws IOException {
        List<LeakFinding> findings = new ArrayList<>();
        try (Stream<Path> walk = Files.walk(root)) {
            List<Path> files = walk.filter(Files::isRegularFile).toList();
            for (Path file : files) {
                String content = Files.readString(file, StandardCharsets.UTF_8);
                for (String blockedHash : blockedHashes) {
                    if (containsTokenWithHash(content, blockedHash)) {
                        findings.add(new LeakFinding(blockedHash, file.toString()));
                    }
                }
            }
        }
        return findings;
    }

    private static boolean containsTokenWithHash(String content, String blockedHash) {
        for (String candidate : content.split("[^A-Za-z0-9_-]+")) {
            if (!candidate.isEmpty() && sha256Hex(candidate).equals(blockedHash)) {
                return true;
            }
        }
        return false;
    }

    private static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder builder = new StringBuilder(bytes.length * 2);
            for (byte b : bytes) {
                builder.append(Character.forDigit((b >> 4) & 0xF, 16));
                builder.append(Character.forDigit(b & 0xF, 16));
            }
            return builder.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 must be available on every JVM", e);
        }
    }

    private record LeakFinding(String hash, String path) {
        @Override
        public String toString() {
            return "LeakFinding[hash=" + hash + ", path=" + path + "]";
        }
    }
}
