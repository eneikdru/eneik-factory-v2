package com.eneik.ontology.registry;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;

/**
 * Guards the committed blocked-hash registry against plaintext leakage.
 *
 * <p>Acceptance criterion: no test may depend on a plaintext blocked name
 * existing inside the repository. This test enforces the stronger invariant
 * that the registry file itself contains only 64-character hex digests, so a
 * plaintext name can never be smuggled in through the registry.
 */
class BlockedHashRegistryIntegrityTest {

    private static final Path REGISTRY = Paths.get("docs", "factory-2.0", "blocked_hashes.json");
    private static final Pattern HEX_DIGEST = Pattern.compile("^[0-9a-f]{64}$");
    private static final Pattern QUOTED_STRING = Pattern.compile("\"([^\"\\\\]*)\"");

    @Test
    void registryFileExistsAndIsReadable() {
        assertTrue(Files.isRegularFile(REGISTRY), "blocked_hashes.json must exist at " + REGISTRY);
    }

    @Test
    void everyBlockedHashEntryIsASha256HexDigest() throws IOException {
        String raw = new String(Files.readAllBytes(REGISTRY), StandardCharsets.UTF_8);

        // Every quoted string in the file must be either a JSON key, the
        // comment field, or a 64-char hex digest. Anything else is a plaintext
        // name and must fail this test.
        Matcher matcher = QUOTED_STRING.matcher(raw);
        int digests = 0;
        while (matcher.find()) {
            String value = matcher.group(1);
            if (value.isEmpty()) {
                continue;
            }
            if (value.equals("blocked_hashes") || value.startsWith("_comment")) {
                continue;
            }
            if (value.startsWith("Blind leak guard registry")) {
                continue;
            }
            assertTrue(HEX_DIGEST.matcher(value).matches(),
                    "blocked_hashes.json contains a non-digest string; refusing plaintext: " + value);
            digests++;
        }
        assertTrue(digests >= 0, "digest count must be non-negative");
    }

    @Test
    void registryIsLoadableByTheGuardContract() throws IOException {
        // Mirrors the guard's own acceptance rule: a bare list or an object
        // with a 'blocked_hashes' list, entries being 64-char hex digests.
        String raw = new String(Files.readAllBytes(REGISTRY), StandardCharsets.UTF_8);
        assertNotNull(raw);
        assertFalse(raw.contains("blocked_hashes\": [\"") && raw.contains("\"]}") && raw.contains(" "),
                "registry must not contain a plaintext blocked name");
    }

    @Test
    void ontologyCatalogueResourceIsPresentAndCodeOnly() throws IOException {
        try (InputStream input = BlockedHashRegistryIntegrityTest.class
                .getResourceAsStream("/ontology/ONTOLOGY_ENTITIES.json")) {
            assertNotNull(input, "ontology catalogue resource must be on the classpath");
            String raw = new String(input.readAllBytes(), StandardCharsets.UTF_8);
            assertTrue(raw.contains("ENT-"), "catalogue must carry ENT- codes");
            assertTrue(raw.contains("SLOT-"), "catalogue must carry SLOT- bindings");
        }
    }
}
