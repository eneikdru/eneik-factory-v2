package com.eneik.factory.verification;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import org.junit.jupiter.api.Test;

/** End-to-end run of LocalVerificationRunner on a clean copy of the repository. */
class LocalVerificationRunnerTest {

    @Test
    void cleanRepositoryPassesWith86EntitiesAndZeroMatches() {
        Path repoRoot = Path.of("").toAbsolutePath();
        LocalVerificationRunner runner = new LocalVerificationRunner(repoRoot);
        LocalVerificationRunner.Result result = runner.run();

        assertTrue(result.passed(), "gate must pass on a clean repository: " + result.messages());
        assertEquals(86, result.entitiesScanned(), "must scan 86 entities");
        assertEquals(0, result.matches(), "must report 0 matches");
    }

    @Test
    void parseMatchCountReadsGuardOutput() {
        assertEquals(0, LocalVerificationRunner.parseMatchCount("matches: 0\n"));
        assertEquals(3, LocalVerificationRunner.parseMatchCount("noise\nmatches: 3\n"));
    }

    @Test
    void countEntitiesRejectsCatalogueWithoutEntitiesKey() throws Exception {
        Path tmp = java.nio.file.Files.createTempFile("catalogue", ".json");
        java.nio.file.Files.writeString(tmp, "{\"other\":[]}");
        try {
            LocalVerificationRunner.countEntities(tmp);
            assertFalse(true, "expected IOException");
        } catch (java.io.IOException expected) {
            assertTrue(expected.getMessage().contains("entities"));
        } finally {
            java.nio.file.Files.deleteIfExists(tmp);
        }
    }
}
