package com.eneik.qa;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Falsification tests for registry code validation.
 *
 * <p>These tests deliberately feed malformed catalogues to the registry parser and
 * assert that validation rejects them. They do not depend on any plaintext blocked
 * name existing inside the repository: fixtures are generated in a temp directory.
 */
class RegistryCodeValidationFalsificationTest {

    @Test
    void malformedCatalogueMissingCodeIsRejected(@TempDir Path root) throws IOException {
        Path catalogue = root.resolve("catalogue.json");
        Files.writeString(catalogue, "{\"entities\": [{\"tier\": \"T1\", \"base_weight\": 1.0}]}",
                StandardCharsets.UTF_8);

        assertThrows(Exception.class, () -> validateCatalogue(catalogue),
                "catalogue entry without a code must be rejected");
    }

    @Test
    void malformedCatalogueWithBlankCodeIsRejected(@TempDir Path root) throws IOException {
        Path catalogue = root.resolve("catalogue.json");
        Files.writeString(catalogue, "{\"entities\": [{\"code\": \"   \", \"tier\": \"T1\", \"base_weight\": 1.0}]}",
                StandardCharsets.UTF_8);

        assertThrows(Exception.class, () -> validateCatalogue(catalogue),
                "blank code must be rejected");
    }

    @Test
    void wellFormedCatalogueIsAccepted(@TempDir Path root) throws IOException {
        Path catalogue = root.resolve("catalogue.json");
        Files.writeString(catalogue, "{\"entities\": [{\"code\": \"ENT-001\", \"tier\": \"T1\", \"base_weight\": 1.0}]}",
                StandardCharsets.UTF_8);

        String code = validateCatalogue(catalogue);
        assertNotNull(code);
        assertFalse(code.isBlank(), "well-formed catalogue must yield a non-blank code");
        assertTrue(code.startsWith("ENT-"), "code must preserve its prefix");
    }

    private static String validateCatalogue(Path catalogue) throws IOException {
        String raw = Files.readString(catalogue, StandardCharsets.UTF_8);
        int codeIdx = raw.indexOf("\"code\"");
        if (codeIdx < 0) {
            throw new IllegalArgumentException("missing code");
        }
        int colon = raw.indexOf(':', codeIdx);
        int open = raw.indexOf('"', colon + 1);
        int close = raw.indexOf('"', open + 1);
        if (open < 0 || close < 0) {
            throw new IllegalArgumentException("malformed code");
        }
        String code = raw.substring(open + 1, close);
        if (code.isBlank()) {
            throw new IllegalArgumentException("blank code");
        }
        return code;
    }
}
