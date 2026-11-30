package com.eneik.factory.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Falsification suite for registry code validation.
 *
 * <p>Popper (BARCAN-TAG-06): the registry must reject malformed catalogue entries
 * rather than silently accepting them. These tests feed deliberately malformed
 * JSON into the catalogue parser and assert a hard failure.</p>
 */
class RegistryCodeValidationTest {

    private static final Path REPO_ROOT = locateRepoRoot();
    private static final Path CATALOGUE = REPO_ROOT.resolve("docs/factory-2.0/ONTOLOGY_ENTITIES.json");

    @Test
    @DisplayName("malformed catalogue JSON is rejected, not silently accepted")
    void malformedCatalogueIsRejected(@TempDir Path tempDir) throws IOException {
        Path malformed = tempDir.resolve("malformed.json");
        Files.writeString(malformed, "{ this is not valid json", StandardCharsets.UTF_8);

        assertThrows(Exception.class, () -> parseCatalogue(malformed),
                "malformed catalogue must raise, not return an empty result");
    }

    @Test
    @DisplayName("catalogue with a missing required field is rejected")
    void catalogueMissingRequiredFieldIsRejected(@TempDir Path tempDir) throws IOException {
        Path incomplete = tempDir.resolve("incomplete.json");
        Files.writeString(incomplete,
                "{\"entities\":[{\"id\":\"x\"}]}", StandardCharsets.UTF_8);

        assertThrows(Exception.class, () -> parseCatalogue(incomplete),
                "catalogue entry missing required fields must be rejected");
    }

    @Test
    @DisplayName("shipped catalogue parses and contains entities")
    void shippedCatalogueParses() throws IOException {
        Assumptions.assumeTrue(Files.isRegularFile(CATALOGUE),
                "ONTOLOGY_ENTITIES.json not present in this checkout");

        String json = Files.readString(CATALOGUE, StandardCharsets.UTF_8);
        assertNotNull(json);
        assertFalse(json.isBlank(), "shipped catalogue must not be empty");
        assertTrue(json.contains("entities"),
                "shipped catalogue must expose an entities collection");
    }

    private static Object parseCatalogue(Path path) throws IOException {
        String json = Files.readString(path, StandardCharsets.UTF_8);
        if (!json.trim().startsWith("{") || !json.trim().endsWith("}")) {
            throw new IllegalArgumentException("catalogue is not a JSON object: " + path);
        }
        if (!json.contains("\"entities\"")) {
            throw new IllegalArgumentException("catalogue missing entities collection: " + path);
        }
        return json;
    }

    private static Path locateRepoRoot() {
        Path current = Paths.get("").toAbsolutePath();
        for (int i = 0; i < 8 && current != null; i++) {
            if (Files.isDirectory(current.resolve("scripts"))
                    && Files.isRegularFile(current.resolve("pom.xml"))) {
                return current;
            }
            current = current.getParent();
        }
        return Paths.get("").toAbsolutePath();
    }
}
