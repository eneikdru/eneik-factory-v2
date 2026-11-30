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
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Falsification tests for the entity leak guard.
 *
 * <p>These tests deliberately inject a blocked token into a fixture tree and assert that the guard
 * refuses the tree. A guard that only passes on a clean tree is not a guard; it must be proven to
 * fail when it must (BARCAN-TAG-06, Popper severe test D008).
 */
class EntityLeakGuardFalsificationTest {

  private static final String GUARD_SCRIPT = "scripts/entity_leak_guard.py";

  @Test
  void injectedBlockedTokenProducesNonZeroExitAndHashOnlyReport(@TempDir Path tempDir)
      throws IOException, InterruptedException {
    String blockedToken = "zz-injected-blocked-token-91fbd29e";
    String blockedHash = sha256Hex(blockedToken);

    Path blockedHashes = tempDir.resolve("blocked_hashes.json");
    Files.writeString(
        blockedHashes,
        "{\"blocked_hashes\": [\"" + blockedHash + "\"]}",
        StandardCharsets.UTF_8);

    Path leakingFile = tempDir.resolve("leaking.txt");
    Files.writeString(
        leakingFile,
        "harmless prefix " + blockedToken + " harmless suffix",
        StandardCharsets.UTF_8);

    ProcessResult result = runGuard(tempDir, blockedHashes);

    assertNotEquals(0, result.exitCode(), "guard must refuse a tree containing a blocked token");
    assertTrue(
        result.stdout().contains(blockedHash),
        "report must name the offending hash; stdout was: " + result.stdout());
    assertTrue(
        result.stdout().contains("leaking.txt"),
        "report must name the offending file path; stdout was: " + result.stdout());
    assertFalse(
        result.stdout().contains(blockedToken),
        "report must never echo the plaintext blocked token; stdout was: " + result.stdout());
  }

  @Test
  void cleanTreePassesWithZeroMatches(@TempDir Path tempDir) throws IOException, InterruptedException {
    Path blockedHashes = tempDir.resolve("blocked_hashes.json");
    Files.writeString(blockedHashes, "{\"blocked_hashes\": []}", StandardCharsets.UTF_8);

    Path cleanFile = tempDir.resolve("clean.txt");
    Files.writeString(cleanFile, "nothing to see here", StandardCharsets.UTF_8);

    ProcessResult result = runGuard(tempDir, blockedHashes);

    assertEquals(0, result.exitCode(), "guard must pass a clean tree; stderr: " + result.stderr());
  }

  @Test
  void repositoryContainsNoPlaintextBlockedName() throws IOException {
    Path blockedHashesPath = Path.of("docs/factory-2.0/blocked_hashes.json");
    assertTrue(Files.exists(blockedHashesPath), "blocked hash catalogue must exist");

    String catalogue = Files.readString(blockedHashesPath, StandardCharsets.UTF_8);
    List<String> hashes = extractHashes(catalogue);
    assertFalse(hashes.isEmpty(), "blocked hash catalogue must not be empty");

    Pattern hashPattern = Pattern.compile("[0-9a-f]{64}");
    try (Stream<Path> files = Files.walk(Path.of("src"), 32)) {
      files
          .filter(Files::isRegularFile)
          .forEach(
              file -> {
                try {
                  String content = Files.readString(file, StandardCharsets.UTF_8);
                  for (String hash : hashes) {
                    assertFalse(
                        content.contains(hash),
                        "plaintext blocked hash " + hash + " must not appear in " + file);
                  }
                  assertFalse(
                      hashPattern.matcher(content).find()
                          && file.toString().contains("blocked"),
                      "test sources must not embed a raw blocked hash: " + file);
                } catch (IOException e) {
                  throw new IllegalStateException("failed reading " + file, e);
                }
              });
    }
  }

  private static List<String> extractHashes(String json) {
    java.util.regex.Matcher matcher =
        Pattern.compile("\"([0-9a-f]{64})\"").matcher(json);
    java.util.List<String> hashes = new java.util.ArrayList<>();
    while (matcher.find()) {
      hashes.add(matcher.group(1));
    }
    return hashes;
  }

  private static ProcessResult runGuard(Path workingDir, Path blockedHashes)
      throws IOException, InterruptedException {
    Path script = Path.of(GUARD_SCRIPT).toAbsolutePath();
    assertTrue(Files.exists(script), "guard script must exist at " + script);

    ProcessBuilder builder =
        new ProcessBuilder(
            "python3",
            script.toString(),
            "--root",
            workingDir.toString(),
            "--blocked-hashes",
            blockedHashes.toString());
    builder.directory(workingDir.toFile());
    Process process = builder.start();
    String stdout = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
    String stderr = new String(process.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);
    int exitCode = process.waitFor();
    return new ProcessResult(exitCode, stdout, stderr);
  }

  private static String sha256Hex(String value) {
    try {
      MessageDigest digest = MessageDigest.getInstance("SHA-256");
      return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException("SHA-256 unavailable", e);
    }
  }

  private record ProcessResult(int exitCode, String stdout, String stderr) {}
}
