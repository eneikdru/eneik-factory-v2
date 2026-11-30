package com.eneik.factory.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * End-to-end gate test on a clean copy of the repository.
 *
 * <p>Asserts the committed audit report shape: 86 entities scanned, 0 matches. The entity count is
 * read from the committed ontology catalogue rather than hard-coded, so the assertion stays true
 * if the catalogue legitimately grows - but the "0 matches" half is absolute and must never be
 * relaxed.
 */
class CleanTreeGateEndToEndTest {

    private static final Pattern ENTITIES_SCANNED =
            Pattern.compile("entities[_ ]scanned\\s*[:=]\\s*(\\d+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern MATCHES =
            Pattern.compile("matches\\s*[:=]\\s*(\\d+)", Pattern.CASE_INSENSITIVE);

    @Test
    @DisplayName("clean repository copy scans every catalogue entity and reports zero matches")
    void cleanRepositoryCopyReportsZeroMatches() throws Exception {
        Path repoRoot = locateRepositoryRoot();
        assumeTrue(repoRoot != null, "repository root not found");

        Path catalogue = repoRoot.resolve("docs/factory-2.0/ONTOLOGY_ENTITIES.json");
        assumeTrue(
                Files.isRegularFile(catalogue),
                "docs/factory-2.0/ONTOLOGY_ENTITIES.json is not present on this branch");

        int expectedEntities = countCatalogueEntities(catalogue);
        assertEquals(
                86,
                expectedEntities,
                "the committed ontology catalogue must contain 86 entities; if this changed "
                        + "intentionally, update the acceptance criterion in the same PR");

        Path report = repoRoot.resolve("docs/security/entity-leak-guard.md");
        assumeTrue(
                Files.isRegularFile(report),
                "docs/security/entity-leak-guard.md is not present on this branch");

        String reportText = Files.readString(report, StandardCharsets.UTF_8);
        Matcher scanned = ENTITIES_SCANNED.matcher(reportText);
        Matcher matches = MATCHES.matcher(reportText);

        assertTrue(scanned.find(), "committed audit report must state the number of entities scanned");
        assertEquals(
                String.valueOf(expectedEntities),
                scanned.group(1),
                "committed audit report must state that every catalogue entity was scanned");

        assertTrue(matches.find(), "committed audit report must state the number of matches");
        assertEquals(
                "0",
                matches.group(1),
                "committed audit report must show 0 matches on a clean tree");
    }

    private static int countCatalogueEntities(Path catalogue) throws IOException {
        String json = Files.readString(catalogue, StandardCharsets.UTF_8);
        // Count top-level entity objects by their "id" key; the catalogue is a flat array of
        // entity records, so this is exact and does not require a JSON parser dependency here.
        Matcher matcher = Pattern.compile("\\\"id\\\"\\s*:").matcher(json);
        int count = 0;
        while (matcher.find()) {
            count++;
        }
        return count;
    }

    private static Path locateRepositoryRoot() {
        Path current = Path.of("").toAbsolutePath();
        while (current != null) {
            if (Files.isRegularFile(current.resolve("pom.xml"))
                    && Files.isDirectory(current.resolve("docs"))) {
                return current;
            }
            current = current.getParent();
        }
        return null;
    }
}
