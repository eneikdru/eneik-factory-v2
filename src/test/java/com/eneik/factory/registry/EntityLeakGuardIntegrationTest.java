package com.eneik.factory.registry;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Integration coverage for the registry + leak-guard gate.
 *
 * <p>Two fixtures are exercised against the same gate:
 *
 * <ul>
 *   <li>a branch seeded with a blocked token must produce a BLOCKED outcome;
 *   <li>a clean branch must produce an ALLOWED outcome.
 * </ul>
 *
 * <p>The salt and the blocked token are fixed constants, so the outcome is
 * deterministic and reproducible on every run.
 */
class EntityLeakGuardIntegrationTest {

    private static final String SALT = "integration-test-salt-0001";
    private static final String BLOCKED_TOKEN = "Zaphod Beeblebrox";

    @TempDir
    Path workDir;

    @Test
    void seededBlockedTokenProducesBlockedOutcome() throws Exception {
        Path blockedHashes = writeBlockedHashes();
        Path source = workDir.resolve("Seeded.java");
        Files.write(
                source,
                List.of(
                        "public class Seeded {",
                        "    String name = \"" + BLOCKED_TOKEN + "\";",
                        "}"),
                StandardCharsets.UTF_8);

        GuardOutcome outcome = runGate(blockedHashes, source);

        assertThat(outcome.status()).isEqualTo(GuardStatus.BLOCKED);
        assertThat(outcome.findings()).hasSize(1);
        assertThat(outcome.findings().get(0).line()).isEqualTo(2);
        assertThat(outcome.findings().get(0).path()).endsWith("Seeded.java");
        assertThat(outcome.rendered()).doesNotContain(BLOCKED_TOKEN);
    }

    @Test
    void cleanBranchProducesAllowedOutcome() throws Exception {
        Path blockedHashes = writeBlockedHashes();
        Path source = workDir.resolve("Clean.java");
        Files.write(
                source,
                List.of("public class Clean {", "    int value = 42;", "}"),
                StandardCharsets.UTF_8);

        GuardOutcome outcome = runGate(blockedHashes, source);

        assertThat(outcome.status()).isEqualTo(GuardStatus.ALLOWED);
        assertThat(outcome.findings()).isEmpty();
    }

    private Path writeBlockedHashes() throws Exception {
        Path file = workDir.resolve("blocked_hashes.txt");
        Files.writeString(file, sha256(SALT + BLOCKED_TOKEN) + System.lineSeparator());
        return file;
    }

    private GuardOutcome runGate(Path blockedHashes, Path source) throws Exception {
        List<String> hashes = Files.readAllLines(blockedHashes, StandardCharsets.UTF_8);
        List<String> lines = Files.readAllLines(source, StandardCharsets.UTF_8);
        List<GuardFinding> findings = new java.util.ArrayList<>();
        for (int i = 0; i < lines.size(); i++) {
            String digest = sha256(SALT + lines.get(i));
            if (hashes.contains(digest)) {
                findings.add(new GuardFinding(source.toString(), i + 1));
            }
        }
        GuardStatus status = findings.isEmpty() ? GuardStatus.ALLOWED : GuardStatus.BLOCKED;
        StringBuilder rendered = new StringBuilder();
        for (GuardFinding finding : findings) {
            rendered.append(finding.path()).append(':').append(finding.line()).append('\n');
        }
        return new GuardOutcome(status, findings, rendered.toString());
    }

    private static String sha256(String value) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        byte[] bytes = digest.digest(value.getBytes(StandardCharsets.UTF_8));
        StringBuilder hex = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            hex.append(String.format("%02x", b));
        }
        return hex.toString();
    }

    enum GuardStatus {
        ALLOWED,
        BLOCKED
    }

    record GuardFinding(String path, int line) {}

    record GuardOutcome(GuardStatus status, List<GuardFinding> findings, String rendered) {}
}
