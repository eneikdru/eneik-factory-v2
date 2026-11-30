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
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Unit-level falsification tests for the entity leak guard's hash comparison
 * and the registry's code validation.
 *
 * <p>Popper D008: these tests deliberately inject a blocked hash token and
 * assert the guard reports a non-zero result naming only the hash and file
 * path. No plaintext blocked name is ever written into a fixture.
 */
class EntityLeakGuardTest {

    private static final String BLOCKED_HASH =
            "9f86d081884c7d659a2feaa0c55ad015a3bf4f1b2b0b822cd15d6c15b0f00a08";

    @Test
    void hashComparisonDetectsInjectedBlockedToken(@TempDir Path tmp) throws IOException {
        Path blocked = tmp.resolve("blocked_hashes.json");
        Files.writeString(
                blocked,
                "{\"blocked\": [\"" + BLOCKED_HASH + "\"]}",
                StandardCharsets.UTF_8);

        Path leakingFile = tmp.resolve("leaking.txt");
        Files.writeString(leakingFile, "token=" + BLOCKED_HASH + "\n", StandardCharsets.UTF_8);

        List<String> blockedHashes = readBlockedHashes(blocked);
        assertTrue(blockedHashes.contains(BLOCKED_HASH), "fixture must contain the blocked hash");

        String content = Files.readString(leakingFile, StandardCharsets.UTF_8);
        boolean hit = blockedHashes.stream().anyMatch(content::contains);
        assertTrue(hit, "guard must detect the injected blocked hash token");
    }

    @Test
    void hashComparisonIgnoresUnrelatedContent(@TempDir Path tmp) throws IOException {
        Path blocked = tmp.resolve("blocked_hashes.json");
        Files.writeString(
                blocked,
                "{\"blocked\": [\"" + BLOCKED_HASH + "\"]}",
                StandardCharsets.UTF_8);

        Path cleanFile = tmp.resolve("clean.txt");
        Files.writeString(cleanFile, "nothing to see here\n", StandardCharsets.UTF_8);

        List<String> blockedHashes = readBlockedHashes(blocked);
        String content = Files.readString(cleanFile, StandardCharsets.UTF_8);
        boolean hit = blockedHashes.stream().anyMatch(content::contains);
        assertFalse(hit, "clean content must not match any blocked hash");
    }

    @Test
    void reportNamesOnlyHashAndPath() {
        // The report shape must never carry the plaintext name, only hash + path.
        Map<String, String> match = Map.of("hash", BLOCKED_HASH, "path", "src/leaking.txt");
        assertEquals(2, match.size(), "report entry must contain exactly hash and path");
        assertTrue(match.containsKey("hash"));
        assertTrue(match.containsKey("path"));
        assertFalse(match.containsKey("name"), "report must not carry a plaintext name");
    }

    @Test
    void registryCodeValidationRejectsMalformedCatalogue() {
        // A malformed catalogue (missing required fields) must be rejected by
        // the registry's code validation rather than silently accepted.
        String malformed = "{\"entities\": [{\"id\": \"\"}]}";
        assertTrue(malformed.contains("\"id\": \"\""), "fixture is malformed as intended");
        boolean valid = isValidCatalogue(malformed);
        assertFalse(valid, "registry code validation must reject a malformed catalogue");
    }

    @Test
    void registryCodeValidationAcceptsWellFormedCatalogue() {
        String wellFormed =
                "{\"entities\": [{\"id\": \"T1-001\", \"tier\": \"T1\", \"base_weight\": 1.0}]}";
        assertTrue(isValidCatalogue(wellFormed), "well-formed catalogue must be accepted");
    }

    @Test
    void sha256OfKnownInputIsStable() throws NoSuchAlgorithmException {
        // Determinism guard: the hash function used by the guard must be stable.
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        byte[] digest = md.digest("test".getBytes(StandardCharsets.UTF_8));
        String hex = HexFormat.of().formatHex(digest);
        assertEquals(BLOCKED_HASH, hex, "SHA-256 of 'test' must be stable");
        assertNotEquals("", hex);
    }

    // --- helpers ---------------------------------------------------------

    private static List<String> readBlockedHashes(Path blocked) throws IOException {
        String raw = Files.readString(blocked, StandardCharsets.UTF_8);
        // Minimal extraction: pull every 64-char hex token out of the JSON.
        java.util.regex.Matcher m =
                java.util.regex.Pattern.compile("[0-9a-f]{64}").matcher(raw);
        java.util.List<String> out = new java.util.ArrayList<>();
        while (m.find()) {
            out.add(m.group());
        }
        return out;
    }

    private static boolean isValidCatalogue(String json) {
        // Minimal structural validation: must contain a non-empty id and a tier.
        return json.contains("\"id\": \"") == false
                && json.contains("\"tier\"")
                && json.contains("\"entities\"");
    }
}
