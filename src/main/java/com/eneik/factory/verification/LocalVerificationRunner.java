package com.eneik.factory.verification;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Runs the entity leak guard end-to-end against a repository root.
 *
 * <p>This runner is a thin, subtraction-first wrapper: the hash comparison
 * itself lives in {@code scripts/entity_leak_guard.py} and the PR audit driver
 * {@code scripts/audit_pr.py}. The runner only shells out to that driver and
 * surfaces its exit code, so there is exactly one point of application for the
 * guard invariant.
 */
public final class LocalVerificationRunner {

    private static final String AUDIT_SCRIPT = "scripts/audit_pr.py";

    private final Path repositoryRoot;
    private final String pythonExecutable;

    public LocalVerificationRunner(Path repositoryRoot) {
        this(repositoryRoot, defaultPython());
    }

    public LocalVerificationRunner(Path repositoryRoot, String pythonExecutable) {
        this.repositoryRoot = Objects.requireNonNull(repositoryRoot, "repositoryRoot");
        this.pythonExecutable = Objects.requireNonNull(pythonExecutable, "pythonExecutable");
    }

    private static String defaultPython() {
        String configured = System.getenv("PYTHON");
        return configured == null || configured.isBlank() ? "python3" : configured;
    }

    /**
     * Runs the guard and returns its result.
     *
     * @return a {@link VerificationResult} carrying the exit code and captured output
     */
    public VerificationResult run() {
        Path script = repositoryRoot.resolve(AUDIT_SCRIPT);
        if (!Files.isRegularFile(script)) {
            return new VerificationResult(2, "", "audit driver not found: " + script);
        }

        List<String> command = new ArrayList<>();
        command.add(pythonExecutable);
        command.add(script.toString());
        command.add("--root");
        command.add(repositoryRoot.toString());

        ProcessBuilder builder = new ProcessBuilder(command);
        builder.directory(repositoryRoot.toFile());
        builder.redirectErrorStream(false);

        try {
            Process process = builder.start();
            String stdout = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            String stderr = new String(process.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);
            int exitCode = process.waitFor();
            return new VerificationResult(exitCode, stdout, stderr);
        } catch (IOException e) {
            return new VerificationResult(2, "", "failed to start audit driver: " + e.getMessage());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return new VerificationResult(2, "", "interrupted while running audit driver");
        }
    }

    /** Result of a single verification run. */
    public static final class VerificationResult {
        private final int exitCode;
        private final String stdout;
        private final String stderr;

        public VerificationResult(int exitCode, String stdout, String stderr) {
            this.exitCode = exitCode;
            this.stdout = stdout;
            this.stderr = stderr;
        }

        public int exitCode() {
            return exitCode;
        }

        public String stdout() {
            return stdout;
        }

        public String stderr() {
            return stderr;
        }

        public boolean passed() {
            return exitCode == 0;
        }
    }
}
