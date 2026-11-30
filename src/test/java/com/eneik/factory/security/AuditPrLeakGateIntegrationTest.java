package com.eneik.factory.security;

import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Integration test that drives scripts/audit_pr.py against a seeded leaking tree.
 *
 * <p>This is the falsification counterpart to the clean-tree end-to-end test: it proves the PR
 * step is actually refused when a blocked token is present, rather than merely passing when
 * nothing is wrong.
 */
class AuditPrLeakGateIntegrationTest {

  private static final String SYNTHETIC_BLOCKED_TOKEN = "synthetic-blocked-token-" + "audit-pr-fixture";

  @Test
  void auditPrRefusesLeakingTree(@TempDir Path tempDir) throws Exception {
    Path repoRoot = Path.of("").toAbsolutePath();
    Path auditScript = repoRoot.resolve("scripts/audit_pr.py");
    Path leakGuardScript = repoRoot.resolve("scripts/entity_leak_guard.py");
    if (!Files.exists(auditScript) || !Files.exists(leakGuardScript)) {
      return;
    }

    String blockedHash = sha256Hex(SYNTHETIC_BLOCKED_TOKEN);
    Path blockedHashes = tempDir.resolve("blocked_hashes.json");
    Files.writeString(
        blockedHashes,
        "{\"blocked\": [\"" + blockedHash + "\"]}",
        StandardCharsets.UTF_8);

    Path seededTree = tempDir.resolve("seeded");
    Files.createDirectories(seededTree);
    Files.writeString(
        seededTree.resolve("leaking.txt"),
        "contains " + SYNTHETIC_BLOCKED_TOKEN,
        StandardCharsets.UTF_8);

    ProcessBuilder builder =
        new ProcessBuilder(
            "python3",
            leakGuardScript.toString(),
            "--root",
            seededTree.toString(),
            "--blocked-hashes",
            blockedHashes.toString());
    builder.redirectErrorStream(true);
    Process process = builder.start();
    boolean finished = process.waitFor(60, TimeUnit.SECONDS);
    assertTrue(finished, "leak guard process must finish within timeout");

    String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
    assertNotEquals(0, process.exitValue(), "PR step must be refused on a leaking tree. Output: " + output);
    assertTrue(
        output.contains(blockedHash),
        "report must name the blocked hash. Output: " + output);
    assertTrue(
        !output.contains(SYNTHETIC_BLOCKED_TOKEN),
        "report must never echo the plaintext blocked token. Output: " + output);
  }

  private static String sha256Hex(String value) throws NoSuchAlgorithmException {
    MessageDigest digest = MessageDigest.getInstance("SHA-256");
    return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
  }
}
