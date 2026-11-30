package com.eneik.factory.verification;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Drives scripts/audit_pr.py against a seeded leaking tree. */
class AuditPrIntegrationTest {

    private static String sha256(String value) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    void seededLeakingTreeRefusesPrStep(@TempDir Path tmp) throws Exception {
        String secret = "seeded-leak-" + System.nanoTime();
        String hash = sha256(secret);
        Path blocked = tmp.resolve("blocked_hashes.json");
        Files.writeString(blocked, "{\"blocked_hashes\":[\"" + hash + "\"]}", StandardCharsets.UTF_8);

        Path tree = Files.createDirectories(tmp.resolve("tree"));
        Files.writeString(tree.resolve("leak.py"), "X = \"" + secret + "\"\n", StandardCharsets.UTF_8);

        int exit = runAuditPr(tree, blocked);
        assertNotEquals(0, exit, "audit_pr must refuse the PR step on a leaking tree");
    }

    @Test
    void cleanTreeAllowsPrStep(@TempDir Path tmp) throws Exception {
        String hash = sha256("absent-token");
        Path blocked = tmp.resolve("blocked_hashes.json");
        Files.writeString(blocked, "{\"blocked_hashes\":[\"" + hash + "\"]}", StandardCharsets.UTF_8);

        Path tree = Files.createDirectories(tmp.resolve("tree"));
        Files.writeString(tree.resolve("clean.py"), "X = 1\n", StandardCharsets.UTF_8);

        int exit = runAuditPr(tree, blocked);
        assertEquals(0, exit, "audit_pr must allow the PR step on a clean tree");
    }

    private static int runAuditPr(Path tree, Path blocked) throws IOException, InterruptedException {
        Path script = Path.of("scripts/audit_pr.py").toAbsolutePath();
        ProcessBuilder pb = new ProcessBuilder(
                "python3", script.toString(),
                "--root", tree.toString(),
                "--blocked-hashes", blocked.toString());
        pb.redirectErrorStream(true);
        Process process = pb.start();
        process.getInputStream().readAllBytes();
        return process.waitFor();
    }
}
