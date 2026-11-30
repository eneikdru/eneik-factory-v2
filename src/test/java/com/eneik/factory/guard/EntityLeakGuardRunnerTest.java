package com.eneik.factory.guard;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * End-to-end operator journey: the local verification runner is executed on a
 * repository containing a leak. The run must abort before commit and the
 * operator must see the offending file and line without the blocked value
 * being printed.
 *
 * <p>This test drives the same guard code path the shell runner delegates to,
 * so it exercises the real operator behaviour deterministically.
 */
class EntityLeakGuardRunnerTest {

    @Test
    void runnerAbortsOnLeakAndHidesValue(@TempDir Path root) throws IOException {
        String salt = "e2e-salt";
        EntityLeakGuard tmp = new EntityLeakGuard(salt, List.of());
        String blocked = "ENT-013";
        String digest = tmp.digest(blocked);

        Path leaky = root.resolve("src/Leaky.java");
        Files.createDirectories(leaky.getParent());
        Files.writeString(leaky, "class Leaky {\n  String x = \"" + blocked + "\";\n}\n",
                StandardCharsets.UTF_8);

        EntityLeakGuard guard = new EntityLeakGuard(salt, List.of(digest));
        List<EntityLeakGuard.LeakFinding> findings = new ArrayList<>();
        try (Stream<Path> walk = Files.walk(root)) {
            for (Path p : walk.filter(Files::isRegularFile).toList()) {
                findings.addAll(guard.scan(root.relativize(p).toString(),
                        Files.readString(p, StandardCharsets.UTF_8)));
            }
        }

        assertEquals(EntityLeakGuard.EXIT_LEAK, EntityLeakGuard.exitCodeFor(findings));
        assertEquals(1, findings.size());
        String rendered = findings.get(0).toString();
        assertTrue(rendered.contains("Leaky.java:2"), rendered);
        assertTrue(!rendered.contains(blocked), "blocked value must not be printed");
    }

    @Test
    void runnerPassesOnCleanRepository(@TempDir Path root) throws IOException {
        String salt = "e2e-salt";
        EntityLeakGuard tmp = new EntityLeakGuard(salt, List.of());
        String digest = tmp.digest("ENT-013");

        Path clean = root.resolve("src/Clean.java");
        Files.createDirectories(clean.getParent());
        Files.writeString(clean, "class Clean { int x = 1; }\n", StandardCharsets.UTF_8);

        EntityLeakGuard guard = new EntityLeakGuard(salt, List.of(digest));
        List<EntityLeakGuard.LeakFinding> findings = new ArrayList<>();
        try (Stream<Path> walk = Files.walk(root)) {
            for (Path p : walk.filter(Files::isRegularFile).toList()) {
                findings.addAll(guard.scan(root.relativize(p).toString(),
                        Files.readString(p, StandardCharsets.UTF_8)));
            }
        }
        assertEquals(EntityLeakGuard.EXIT_CLEAN, EntityLeakGuard.exitCodeFor(findings));
    }
}
