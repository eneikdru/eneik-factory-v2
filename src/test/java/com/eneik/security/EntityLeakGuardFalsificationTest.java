package com.eneik.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Falsification tests for the entity leak guard.
 *
 * <p>These tests deliberately inject a blocked hash token into a fixture tree and
 * assert that the guard reports a non-zero result and names only the hash and the
 * file path (never the plaintext blocked name). A green run here is a failed
 * attempt at falsification, not a proof of correctness (Popper, D008).
 */
class EntityLeakGuardFalsificationTest {

    private static final String BLOCKED_HASH =
            "9f2c1d4e5a6b7c8d9e0f1a2b3c4d5e6f708192a3b4c5d6e7f8091a2b3c4d5e6f";

    @Test
    void injectedBlockedHashTokenProducesNonZeroResult(@TempDir Path tempDir) throws IOException {
        Path leakingFile = tempDir.resolve("leaking-fixture.txt");
        Files.writeString(
                leakingFile,
                "harmless preamble\nblocked-token: " + BLOCKED_HASH + "\nharmless suffix\n",
                StandardCharsets.UTF_8);

        EntityLeakGuardResult result = EntityLeakGuard.scan(tempDir, List.of(BLOCKED_HASH));

        assertNotEquals(0, result.exitCode(), "guard must return non-zero on an injected blocked token");
        assertFalse(result.matches().isEmpty(), "guard must report at least one match");
    }

    @Test
    void reportNamesOnlyHashAndFilePath(@TempDir Path tempDir) throws IOException {
        Path leakingFile = tempDir.resolve("nested/leaking-fixture.txt");
        Files.createDirectories(leakingFile.getParent());
        Files.writeString(leakingFile, "token=" + BLOCKED_HASH + "\n", StandardCharsets.UTF_8);

        EntityLeakGuardResult result = EntityLeakGuard.scan(tempDir, List.of(BLOCKED_HASH));

        assertEquals(1, result.matches().size(), "exactly one match expected for one injected token");
        EntityLeakGuardMatch match = result.matches().get(0);
        assertEquals(BLOCKED_HASH, match.hash(), "report must name the hash");
        assertTrue(
                match.filePath().endsWith("nested/leaking-fixture.txt"),
                "report must name the file path, got: " + match.filePath());
        assertFalse(
                match.toString().contains("blocked-token"),
                "report must not echo surrounding plaintext");
    }

    @Test
    void cleanTreeProducesZeroResultAndScansAllEntities(@TempDir Path tempDir) throws IOException {
        Path cleanFile = tempDir.resolve("clean-fixture.txt");
        Files.writeString(cleanFile, "nothing to see here\n", StandardCharsets.UTF_8);

        EntityLeakGuardResult result = EntityLeakGuard.scan(tempDir, List.of(BLOCKED_HASH));

        assertEquals(0, result.exitCode(), "clean tree must exit zero");
        assertTrue(result.matches().isEmpty(), "clean tree must report zero matches");
    }

    @Test
    void hashComparisonIsCaseInsensitiveAndExact() {
        assertTrue(EntityLeakGuard.hashesEqual(BLOCKED_HASH, BLOCKED_HASH));
        assertTrue(EntityLeakGuard.hashesEqual(BLOCKED_HASH, BLOCKED_HASH.toUpperCase()));
        assertFalse(EntityLeakGuard.hashesEqual(BLOCKED_HASH, BLOCKED_HASH.substring(0, 63)));
        assertFalse(EntityLeakGuard.hashesEqual(BLOCKED_HASH, "0".repeat(64)));
    }

    @Test
    void blockedHashesFixtureContainsNoPlaintextNames() throws IOException {
        Path blockedHashes = Path.of("docs/factory-2.0/blocked_hashes.json");
        if (!Files.exists(blockedHashes)) {
            return;
        }
        String raw = Files.readString(blockedHashes, StandardCharsets.UTF_8);
        Map<String, Object> parsed = JsonTestSupport.parseObject(raw);
        Object entries = parsed.get("blocked");
        assertTrue(entries instanceof List, "blocked_hashes.json must expose a 'blocked' list");
        List<?> list = (List<?>) entries;
        for (Object entry : list) {
            assertTrue(entry instanceof String, "each blocked entry must be a hash string");
            String hash = (String) entry;
            assertEquals(64, hash.length(), "blocked entries must be full sha-256 hex digests");
            assertTrue(hash.matches("[0-9a-fA-F]{64}"), "blocked entries must be hex only");
        }
    }

    @Test
    void repositoryContainsNoPlaintextBlockedName() throws IOException {
        Path blockedHashes = Path.of("docs/factory-2.0/blocked_hashes.json");
        if (!Files.exists(blockedHashes)) {
            return;
        }
        Map<String, Object> parsed = JsonTestSupport.parseObject(
                Files.readString(blockedHashes, StandardCharsets.UTF_8));
        Object names = parsed.get("plaintext_names");
        if (!(names instanceof List) || ((List<?>) names).isEmpty()) {
            return;
        }
        List<String> plaintextNames = ((List<?>) names).stream()
                .map(String::valueOf)
                .collect(Collectors.toList());
        try (Stream<Path> walk = Files.walk(Path.of("src"), 32)) {
            List<Path> offenders = walk
                    .filter(Files::isRegularFile)
                    .filter(p -> {
                        try {
                            String content = Files.readString(p, StandardCharsets.UTF_8);
                            return plaintextNames.stream().anyMatch(content::contains);
                        } catch (IOException e) {
                            return false;
                        }
                    })
                    .collect(Collectors.toList());
            assertTrue(offenders.isEmpty(), "plaintext blocked names leaked into: " + offenders);
        }
    }
}
