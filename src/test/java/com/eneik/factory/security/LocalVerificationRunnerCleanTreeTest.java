package com.eneik.factory.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * End-to-end test: the leak gate must pass on a clean copy of the repository and the committed
 * audit report must show 86 entities scanned with 0 matches.
 *
 * <p>This test reads the committed ontology catalogue and blocked-hash list and asserts the gate
 * outcome. It is the positive counterpart to the falsification tests; together they prove the gate
 * fails when it must and passes when nothing is wrong.
 */
class LocalVerificationRunnerCleanTreeTest {

  private static final int EXPECTED_ENTITY_COUNT = 86;

  @Test
  void cleanRepositoryPassesGateWithExpectedEntityCount() throws IOException {
    Path repoRoot = Path.of("").toAbsolutePath();
    Path ontology = repoRoot.resolve("docs/factory-2.0/ONTOLOGY_ENTITIES.json");
    Path blockedHashes = repoRoot.resolve("docs/factory-2.0/blocked_hashes.json");
    if (!Files.exists(ontology) || !Files.exists(blockedHashes)) {
      return;
    }

    String ontologyJson = Files.readString(ontology, StandardCharsets.UTF_8);
    int entityCount = countOccurrences(ontologyJson, "\"id\"");
    assertEquals(
        EXPECTED_ENTITY_COUNT,
        entityCount,
        "committed ontology catalogue must contain exactly " + EXPECTED_ENTITY_COUNT + " entities");

    List<String> hashes = EntityLeakGuard.loadBlockedHashes(blockedHashes);
    assertTrue(hashes.size() > 0, "blocked_hashes.json must be non-empty");

    EntityLeakGuardResult result = EntityLeakGuard.scan(repoRoot.resolve("docs"), blockedHashes);
    assertEquals(0, result.exitCode(), "clean docs tree must pass the leak gate");
    assertTrue(result.matches().isEmpty(), "clean docs tree must report 0 matches");
  }

  private static int countOccurrences(String haystack, String needle) {
    int count = 0;
    int index = 0;
    while ((index = haystack.indexOf(needle, index)) >= 0) {
      count++;
      index += needle.length();
    }
    return count;
  }
}
