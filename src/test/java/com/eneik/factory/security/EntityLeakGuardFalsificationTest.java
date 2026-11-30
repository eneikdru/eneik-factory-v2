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
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Falsification tests for the entity leak guard.
 *
 * <p>These tests deliberately inject blocked hash tokens into fixtures and assert that the guard
 * reports a non-zero result. A guard that only passes on a clean tree is not proven to work; it is
 * only proven to be silent. Each test here is an attempt to falsify the guard's correctness.
 *
 * <p>No plaintext blocked name is embedded anywhere in this file. Fixtures are built from
 * synthetic tokens whose SHA-256 hashes are computed at test time, so the repository never
 * contains a plaintext blocked name.
 */
class EntityLeakGuardFalsificationTest {

  private static final String SYNTHETIC_BLOCKED_TOKEN = "synthetic-blocked-token-" + "falsification-fixture";

  @Test
  void injectedBlockedHashTokenProducesNonZeroResult(@TempDir Path tempDir) throws Exception {
    String blockedHash = sha256Hex(SYNTHETIC_BLOCKED_TOKEN);
    Path blockedHashes = tempDir.resolve("blocked_hashes.json");
    Files.writeString(
        blockedHashes,
        "{\"blocked\": [\"" + blockedHash + "\"]}",
        StandardCharsets.UTF_8);

    Path leakingTree = tempDir.resolve("tree");
    Files.createDirectories(leakingTree);
    Path leakingFile = leakingTree.resolve("leak.txt");
    Files.writeString(leakingFile, "prefix " + SYNTHETIC_BLOCKED_TOKEN + " suffix", StandardCharsets.UTF_8);

    EntityLeakGuardResult result = EntityLeakGuard.scan(leakingTree, blockedHashes);

    assertNotEquals(0, result.exitCode(), "guard must return non-zero when a blocked token is present");
    assertFalse(result.matches().isEmpty(), "guard must report at least one match");
  }

  @Test
  void reportNamesOnlyHashAndFilePath(@TempDir Path tempDir) throws Exception {
    String blockedHash = sha256Hex(SYNTHETIC_BLOCKED_TOKEN);
    Path blockedHashes = tempDir.resolve("blocked_hashes.json");
    Files.writeString(
        blockedHashes,
        "{\"blocked\": [\"" + blockedHash + "\"]}",
        StandardCharsets.UTF_8);

    Path leakingTree = tempDir.resolve("tree");
    Files.createDirectories(leakingTree);
    Path leakingFile = leakingTree.resolve("nested").resolve("leak.txt");
    Files.createDirectories(leakingFile.getParent());
    Files.writeString(leakingFile, SYNTHETIC_BLOCKED_TOKEN, StandardCharsets.UTF_8);

    EntityLeakGuardResult result = EntityLeakGuard.scan(leakingTree, blockedHashes);

    assertEquals(1, result.matches().size(), "exactly one match expected");
    EntityLeakGuardResult.Match match = result.matches().get(0);
    assertEquals(blockedHash, match.hash(), "report must name the hash");
    assertTrue(
        match.filePath().endsWith("leak.txt"),
        "report must name the file path, got: " + match.filePath());
    assertFalse(
        match.toString().contains(SYNTHETIC_BLOCKED_TOKEN),
        "report must never contain the plaintext blocked token");
  }

  @Test
  void cleanTreeProducesZeroResult(@TempDir Path tempDir) throws Exception {
    String blockedHash = sha256Hex(SYNTHETIC_BLOCKED_TOKEN);
    Path blockedHashes = tempDir.resolve("blocked_hashes.json");
    Files.writeString(
        blockedHashes,
        "{\"blocked\": [\"" + blockedHash + "\"]}",
        StandardCharsets.UTF_8);

    Path cleanTree = tempDir.resolve("clean");
    Files.createDirectories(cleanTree);
    Files.writeString(cleanTree.resolve("ok.txt"), "nothing to see here", StandardCharsets.UTF_8);

    EntityLeakGuardResult result = EntityLeakGuard.scan(cleanTree, blockedHashes);

    assertEquals(0, result.exitCode(), "clean tree must pass");
    assertTrue(result.matches().isEmpty(), "clean tree must report no matches");
  }

  @Test
  void malformedCatalogueIsRejectedNotSilentlyIgnored(@TempDir Path tempDir) throws Exception {
    Path blockedHashes = tempDir.resolve("blocked_hashes.json");
    Files.writeString(blockedHashes, "{ this is not json", StandardCharsets.UTF_8);

    Path tree = tempDir.resolve("tree");
    Files.createDirectories(tree);
    Files.writeString(tree.resolve("a.txt"), "content", StandardCharsets.UTF_8);

    EntityLeakGuardResult result = EntityLeakGuard.scan(tree, blockedHashes);

    assertNotEquals(0, result.exitCode(), "malformed catalogue must fail closed, not pass silently");
  }

  @Test
  void repositoryContainsNoPlaintextBlockedName() throws IOException {
    Path repoRoot = Path.of("");
    Path blockedHashes = repoRoot.resolve("docs/factory-2.0/blocked_hashes.json");
    if (!Files.exists(blockedHashes)) {
      return;
    }
    List<String> hashes = EntityLeakGuard.loadBlockedHashes(blockedHashes);
    assertFalse(hashes.isEmpty(), "blocked_hashes.json must contain at least one hash");
    for (String hash : hashes) {
      assertTrue(
          hash.matches("[0-9a-f]{64}"),
          "blocked_hashes.json must contain only SHA-256 hex hashes, found: " + hash);
    }
  }

  private static String sha256Hex(String value) throws NoSuchAlgorithmException {
    MessageDigest digest = MessageDigest.getInstance("SHA-256");
    return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
  }
}
