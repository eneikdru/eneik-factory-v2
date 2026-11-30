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
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Integration test: drive the PR audit against a seeded leaking tree and assert the PR step is
 * refused with a non-zero exit code (BARCAN-TAG-06, Tarski T-schema: the PASS status is true only
 * if the refusal actually happened in a real process run).
 */
class AuditPrLeakRefusalIntegrationTest {

  private static final String AUDIT_SCRIPT = "scripts/audit_pr.py";

  @Test
  void auditPrRefusesSeededLeakingTree(@TempDir Path tempDir)
      throws IOException, InterruptedException {
    Path auditScript = Path.of(AUDIT_SCRIPT).toAbsolutePath();
    assertTrue(Files.exists(auditScript), "audit script must exist at " + auditScript);

    String blockedToken = "zz-seeded-leak-91fbd29e";
    String blockedHash = sha256Hex(blockedToken);

    Path blockedHashes = tempDir.resolve("blocked_hashes.json");
    Files.writeString(
        blockedHashes,
        "{\"blocked_hashes\": [\"" + blockedHash + "\"]}",
        StandardCharsets.UTF_8);

    Path leakingFile = tempDir.resolve("seeded_leak.txt");
    Files.writeString(leakingFile, blockedToken, StandardCharsets.UTF_8);

    ProcessBuilder builder =
        new ProcessBuilder(
            "python3",
            auditScript.toString(),
            "--root",
            tempDir.toString(),
            "--blocked-hashes",
            blockedHashes.toString());
    builder.directory(tempDir.toFile());
    Process process = builder.start();
    String stdout = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
    String stderr = new String(process.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);
    int exitCode = process.waitFor();

    assertNotEquals(
        0,
        exitCode,
        "audit_pr must refuse a leaking tree; stdout: " + stdout + " stderr: " + stderr);
  }

  private static String sha256Hex(String value) {
    try {
      MessageDigest digest = MessageDigest.getInstance("SHA-256");
      return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException("SHA-256 unavailable", e);
    }
  }
}
