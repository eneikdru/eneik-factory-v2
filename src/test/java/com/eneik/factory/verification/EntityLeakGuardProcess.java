package com.eneik.factory.verification;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/** Test helper that drives scripts/entity_leak_guard.py as a subprocess. */
final class EntityLeakGuardProcess {

    private EntityLeakGuardProcess() {
    }

    static int run(Path tree, Path blockedHashes, Path report) throws IOException, InterruptedException {
        Path guard = Path.of("scripts/entity_leak_guard.py").toAbsolutePath();
        ProcessBuilder pb = new ProcessBuilder(
                "python3", guard.toString(),
                "--root", tree.toString(),
                "--blocked-hashes", blockedHashes.toString(),
                "--report", report.toString());
        pb.redirectErrorStream(true);
        Process process = pb.start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        int exit = process.waitFor();
        if (!Files.exists(report)) {
            Files.writeString(report, output, StandardCharsets.UTF_8);
        }
        return exit;
    }
}
